package com.practiceprod.problems.r13;

import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * R13 · "Recently viewed" writes slow down the main database. 500 customers view 10 products each; after every
 * view the page shows their last 20.
 * Broken: INSERT a row per view + SELECT ... ORDER BY viewed_at DESC LIMIT 20; the table keeps every view forever.
 * Fixed: a capped list per customer: LPUSH + LTRIM 0 19 + LRANGE in one Lua call (one round trip, no table).
 */
@RestController
@RequestMapping("/api/problems/r13")
public class R13RecentlyViewedController {

    static final int CUSTOMERS = 500;
    static final int VIEWS = 5000;
    static final int KEEP = 20;
    static final Duration LIST_TTL = Duration.ofMinutes(10);   // lab clean-up; real lists can live for weeks

    /** one round trip: add the view, cap the list, read it back */
    @SuppressWarnings("rawtypes")
    static final RedisScript<List> PUSH_AND_READ = RedisScript.of("""
            redis.call('LPUSH', KEYS[1], ARGV[1])
            redis.call('LTRIM', KEYS[1], 0, tonumber(ARGV[2]) - 1)
            redis.call('EXPIRE', KEYS[1], ARGV[3])
            return redis.call('LRANGE', KEYS[1], 0, -1)
            """, List.class);

    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;

    public R13RecentlyViewedController(JdbcTemplate jdbc, StringRedisTemplate redis) {
        this.jdbc = jdbc;
        this.redis = redis;
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        String run = Load.runId();
        long customerBase = Math.abs(run.hashCode() % 1_000_000L) * 1000;   // fresh customer ids per run
        Load.Result r = Load.run(VIEWS, 20, i -> {
            long customer = customerBase + i % CUSTOMERS;
            long product = 1 + (i * 7919L) % 50_000;
            if (m == Mode.BROKEN) {
                jdbc.update("insert into lab_r13_recent (customer_id, product_id) values (?, ?)", customer, product);
                jdbc.queryForList("select product_id from lab_r13_recent where customer_id = ? order by viewed_at desc limit 20", Long.class, customer);
            } else {
                redis.execute(PUSH_AND_READ, List.of("lab:r13:recent:" + run + ":" + customer),
                        String.valueOf(product), String.valueOf(KEEP), String.valueOf(LIST_TTL.toSeconds()));
            }
        });
        Long rows = jdbc.queryForObject("select count(*) from lab_r13_recent", Long.class);
        List<LabRun.Metric> metrics = new ArrayList<>(r.latencyMetrics());
        metrics.add(metric("Rows written to Postgres", m == Mode.BROKEN ? Load.num(VIEWS) : "0"));
        metrics.add(metric("Kept per customer", m == Mode.BROKEN ? "every view, forever" : "last " + KEEP + " (LTRIM)"));
        metrics.add(metric("recently_viewed table size now", Load.num(rows == null ? 0 : rows) + " rows"));
        String summary = m == Mode.BROKEN
                ? "Every view is an INSERT plus an ORDER BY on a table that only grows (" + Load.num(rows == null ? 0 : rows) + " rows now)."
                : "LPUSH + LTRIM + LRANGE in one Lua call per view; each list never holds more than " + KEEP + " items. No database writes.";
        return new LabRun("R13", m.id(), m == Mode.FIXED, summary, metrics);
    }
}
