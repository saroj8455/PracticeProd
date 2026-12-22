package com.practiceprod.problems.r07;

import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations.TypedTuple;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * R07 · "Top 10 products right now" takes seconds.
 * Broken: GROUP BY over 2.5M order_item rows on every request.
 * Fixed: a sorted set (product -> units sold); ZINCRBY on each sale, ZREVRANGE 0 9 to read.
 */
@RestController
@RequestMapping("/api/problems/r07")
public class R07TopSellersController {

    static final String KEY = "lab:r07:top-products";
    static final int REQUESTS = 8;
    static final int CONCURRENCY = 2;
    static final String TOP_SQL = """
            select p.id, p.name, sum(oi.quantity) as qty
            from order_item oi join product p on p.id = oi.product_id
            group by p.id, p.name
            order by qty desc, p.id
            limit 10
            """;

    public record Seller(long id, String name, long quantity) {}

    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;

    public R07TopSellersController(JdbcTemplate jdbc, StringRedisTemplate redis) {
        this.jdbc = jdbc;
        this.redis = redis;
    }

    /** on each sale (the fixed design): keeps the ranking current without any GROUP BY */
    public void recordSale(long productId, int quantity) {
        redis.opsForZSet().incrementScore(KEY, String.valueOf(productId), quantity);
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode, @RequestParam(defaultValue = "false") boolean rebuild) {
        Mode m = Mode.parse(mode);
        String build = "already built";
        if (m == Mode.FIXED && (rebuild || !Boolean.TRUE.equals(redis.hasKey(KEY)))) {
            build = Load.ms(Load.time(this::buildRanking)) + " (once, from order_item)";
        }
        AtomicReference<List<Seller>> top = new AtomicReference<>(List.of());
        Load.Result r = Load.run(REQUESTS, CONCURRENCY, i -> top.set(m == Mode.BROKEN ? fromSql() : fromRedis()));

        List<LabRun.Metric> metrics = new ArrayList<>(r.latencyMetrics());
        metrics.add(metric("Read per request", m == Mode.BROKEN ? "2.5M order items, grouped and sorted" : "10 entries of a sorted set + 1 lookup of 10 names"));
        Seller first = top.get().isEmpty() ? null : top.get().get(0);
        metrics.add(metric("No. 1 seller", first == null ? "—" : first.name() + " (" + Load.num(first.quantity()) + " units)"));
        boolean same = true;
        if (m == Mode.FIXED) {
            metrics.add(metric("Ranking build", build));
            same = fromSql().stream().map(Seller::quantity).toList().equals(top.get().stream().map(Seller::quantity).toList());
            metrics.add(metric("Same top 10 as SQL", same ? "yes" : "no"));
        }
        String summary = m == Mode.BROKEN
                ? "Each request grouped 2.5M rows to find 10 products: p95 " + Load.ms(r.p95()) + "."
                : "Reading the top 10 from a sorted set takes " + Load.ms(r.p95()) + " at p95; each sale would just ZINCRBY one member.";
        return new LabRun("R07", m.id(), m == Mode.FIXED && same, summary, metrics);
    }

    private List<Seller> fromSql() {
        return jdbc.query(TOP_SQL, (rs, n) -> new Seller(rs.getLong("id"), rs.getString("name"), rs.getLong("qty")));
    }

    private List<Seller> fromRedis() {
        Set<TypedTuple<String>> tuples = redis.opsForZSet().reverseRangeWithScores(KEY, 0, 9);
        if (tuples == null || tuples.isEmpty()) return List.of();
        List<Long> ids = tuples.stream().map(t -> Long.parseLong(t.getValue())).toList();
        Map<Long, String> names = jdbc.query("select id, name from product where id = any(?)",
                        ps -> ps.setArray(1, ps.getConnection().createArrayOf("bigint", ids.toArray())),
                        (rs, n) -> Map.entry(rs.getLong(1), rs.getString(2)))
                .stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        return tuples.stream().map(t -> {
            long id = Long.parseLong(t.getValue());
            return new Seller(id, names.getOrDefault(id, "#" + id), t.getScore() == null ? 0 : t.getScore().longValue());
        }).toList();
    }

    /** one-time load of the ranking (in production: on deploy, then kept current by recordSale) */
    private void buildRanking() {
        redis.delete(KEY);
        Set<TypedTuple<String>> batch = new HashSet<>();
        jdbc.query("select product_id, sum(quantity) from order_item group by product_id", rs -> {
            batch.add(TypedTuple.of(String.valueOf(rs.getLong(1)), (double) rs.getLong(2)));
            if (batch.size() == 5000) {
                redis.opsForZSet().add(KEY, batch);
                batch.clear();
            }
        });
        if (!batch.isEmpty()) redis.opsForZSet().add(KEY, batch);
    }
}
