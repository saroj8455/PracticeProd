package com.practiceprod.problems.r10;

import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * R10 · "Unique customers per day" is slow and grows with the table.
 * Broken: COUNT(DISTINCT customer_id) grouped by day over 1M orders, on every request.
 * Fixed: one HyperLogLog per day (PFADD on each order, PFCOUNT to read; 12 KB each, ~0.8% error).
 */
@RestController
@RequestMapping("/api/problems/r10")
public class R10UniqueVisitorsController {

    static final String PREFIX = "lab:r10:uv:";
    static final String ALL = PREFIX + "all";
    static final String DAYS = "lab:r10:days";

    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;
    private final JdbcTemplate streaming;   // own template: fetch size 10k, so 1M rows stream through a cursor
    private final TransactionTemplate tx;

    public R10UniqueVisitorsController(JdbcTemplate jdbc, DataSource dataSource, StringRedisTemplate redis, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.redis = redis;
        this.tx = tx;
        this.streaming = new JdbcTemplate(dataSource);
        this.streaming.setFetchSize(10_000);
    }

    /** the fixed design's write path: one PFADD per order */
    public void recordOrder(String day, long customerId) {
        redis.opsForHyperLogLog().add(PREFIX + day, String.valueOf(customerId));
        redis.opsForHyperLogLog().add(ALL, String.valueOf(customerId));
        redis.opsForSet().add(DAYS, day);
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode, @RequestParam(defaultValue = "false") boolean rebuild) {
        Mode m = Mode.parse(mode);
        if (m == Mode.BROKEN) {
            long[] result = new long[2];
            double millis = Load.median(3, () -> {
                result[0] = jdbc.query("select created_at::date as d, count(distinct customer_id) from orders group by d",
                        (rs, n) -> rs.getLong(2)).size();
                Long all = jdbc.queryForObject("select count(distinct customer_id) from orders", Long.class);
                result[1] = all == null ? 0 : all;
            });
            List<LabRun.Metric> metrics = List.of(
                    metric("Query time (median of 3)", Load.ms(millis)),
                    metric("Rows read per request", "all 10,00,000 orders"),
                    metric("Days counted", result[0]),
                    metric("Unique customers (all days)", Load.num(result[1]) + " (exact)"));
            return new LabRun("R10", m.id(), false,
                    "Exact, but every request scans and de-duplicates all orders: " + Load.ms(millis) + ", and it grows with the table.", metrics);
        }

        String build = "already built";
        if (rebuild || !Boolean.TRUE.equals(redis.hasKey(ALL))) build = Load.ms(Load.time(this::build)) + " (once, from orders)";
        long[] result = new long[2];
        double millis = Load.median(3, () -> {
            Set<String> days = redis.opsForSet().members(DAYS);
            List<String> dayList = days == null ? List.of() : new ArrayList<>(days);
            List<Object> counts = redis.executePipelined((RedisCallback<Object>) c -> {
                for (String d : dayList) c.hyperLogLogCommands().pfCount((PREFIX + d).getBytes(StandardCharsets.UTF_8));
                return null;
            });
            result[0] = counts.size();
            Long all = redis.opsForHyperLogLog().size(ALL);
            result[1] = all == null ? 0 : all;
        });
        Long exact = jdbc.queryForObject("select count(distinct customer_id) from orders", Long.class);
        double error = exact == null || exact == 0 ? 0 : Math.abs(result[1] - exact) * 100.0 / exact;
        List<LabRun.Metric> metrics = List.of(
                metric("Query time (median of 3)", Load.ms(millis)),
                metric("Read per request", result[0] + " PFCOUNTs, pipelined"),
                metric("Redis memory", Load.num(memoryKb()) + " KB for " + (result[0] + 1) + " counters"),
                metric("Unique customers (all days)", "~" + Load.num(result[1]) + " (exact " + Load.num(exact == null ? 0 : exact)
                        + ", error " + String.format(Locale.ROOT, "%.2f", error) + "%)"),
                metric("Counter build", build));
        return new LabRun("R10", m.id(), error < 2, "HyperLogLog answers in " + Load.ms(millis)
                + " with a fixed 12 KB per counter, and stays that fast as orders grow. The price: about 1% error.", metrics);
    }

    /** one-time load from the orders table (then kept current by recordOrder) */
    private void build() {
        Set<String> old = redis.opsForSet().members(DAYS);
        if (old != null) redis.delete(old.stream().map(d -> PREFIX + d).toList());
        redis.delete(List.of(DAYS, ALL));
        Map<String, List<String>> buffer = new HashMap<>();
        tx.executeWithoutResult(status -> {
            streaming.query("select created_at::date, customer_id from orders", rs -> {
                List<String> ids = buffer.computeIfAbsent(rs.getString(1), d -> new ArrayList<>());
                ids.add(rs.getString(2));
                if (ids.size() == 5000) flush(rs.getString(1), ids);
            });
        });
        buffer.forEach(this::flush);
        Set<String> days = buffer.keySet();
        redis.opsForSet().add(DAYS, days.toArray(String[]::new));
        redis.opsForHyperLogLog().union(ALL, days.stream().map(d -> PREFIX + d).toArray(String[]::new));
    }

    private void flush(String day, List<String> ids) {
        if (ids.isEmpty()) return;
        redis.opsForHyperLogLog().add(PREFIX + day, ids.toArray(String[]::new));
        ids.clear();
    }

    /** a HyperLogLog is a plain string (sparse or dense, at most ~12 KB): STRLEN is its size */
    private long memoryKb() {
        Set<String> days = redis.opsForSet().members(DAYS);
        List<String> keys = new ArrayList<>(days == null ? Set.of() : days).stream().map(d -> PREFIX + d).collect(java.util.stream.Collectors.toList());
        keys.add(ALL);
        List<Object> sizes = redis.executePipelined((RedisCallback<Object>) c -> {
            for (String k : keys) c.stringCommands().strLen(k.getBytes(StandardCharsets.UTF_8));
            return null;
        });
        return sizes.stream().mapToLong(o -> o instanceof Long l ? l : 0).sum() / 1024;
    }
}
