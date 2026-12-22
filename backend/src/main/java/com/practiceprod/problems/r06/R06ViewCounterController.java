package com.practiceprod.problems.r06;

import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * R06 · A view counter makes every request wait. 1,000 views of one popular product, 40 users at a time.
 * Broken: UPDATE ... SET views = views + 1 on the same row for every view (hot row, P160).
 * Fixed: INCR in Redis per view; a flush job adds the total to the row (here: once, at the end).
 */
@RestController
@RequestMapping("/api/problems/r06")
public class R06ViewCounterController {

    static final int VIEWS = 1000;
    static final int CONCURRENCY = 40;
    static final long PRODUCT = 1;
    static final String KEY = "lab:r06:views:" + PRODUCT;

    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;

    public R06ViewCounterController(JdbcTemplate jdbc, StringRedisTemplate redis) {
        this.jdbc = jdbc;
        this.redis = redis;
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        jdbc.update("insert into lab_r06_views (product_id, views) values (?, 0) on conflict (product_id) do update set views = 0", PRODUCT);
        redis.delete(KEY);

        Load.Result r = Load.run(VIEWS, CONCURRENCY, i -> {
            if (m == Mode.BROKEN) jdbc.update("update lab_r06_views set views = views + 1 where product_id = ?", PRODUCT);
            else redis.opsForValue().increment(KEY);
        });
        String flush = "—";
        if (m == Mode.FIXED) {
            flush = Load.ms(Load.time(() -> {
                String delta = redis.opsForValue().getAndDelete(KEY);   // GETDEL: no view is counted twice or lost
                if (delta != null) jdbc.update("update lab_r06_views set views = views + ? where product_id = ?", Long.parseLong(delta), PRODUCT);
            }));
        }
        Long total = jdbc.queryForObject("select views from lab_r06_views where product_id = ?", Long.class, PRODUCT);
        List<LabRun.Metric> metrics = new ArrayList<>(r.latencyMetrics());
        metrics.add(metric("Row updates in Postgres", m == Mode.BROKEN ? VIEWS + " (all on one row)" : "1 (flush)"));
        if (m == Mode.FIXED) metrics.add(metric("Flush to Postgres", flush));
        metrics.add(metric("Views stored in the DB", Load.num(total == null ? 0 : total) + " of " + Load.num(VIEWS)));
        String summary = m == Mode.BROKEN
                ? "Every view waited for the same row lock (and a pool connection): p95 " + Load.ms(r.p95()) + " just to count a view."
                : "Views are counted with INCR in Redis (p95 " + Load.ms(r.p95()) + "); one UPDATE adds the total to the row. Nothing lost.";
        return new LabRun("R06", m.id(), m == Mode.FIXED && total != null && total == VIEWS, summary, metrics);
    }
}
