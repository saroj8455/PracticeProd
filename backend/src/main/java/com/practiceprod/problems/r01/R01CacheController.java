package com.practiceprod.problems.r01;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.practiceprod.api.dashboard.DashboardController;
import com.practiceprod.api.dashboard.DashboardController.DashboardStats;
import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * R01 · The same slow reads hit the database again and again.
 * Broken: every request runs the dashboard aggregates over 1M orders.
 * Fixed: cache-aside in Redis (JSON value, TTL 30 s), shared by every pod.
 */
@RestController
@RequestMapping("/api/problems/r01")
public class R01CacheController {

    static final String KEY = "lab:r01:dashboard-stats";
    static final Duration TTL = Duration.ofSeconds(30);
    static final int REQUESTS = 24;
    static final int CONCURRENCY = 6;

    private final DashboardController dashboard;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    public R01CacheController(DashboardController dashboard, StringRedisTemplate redis, ObjectMapper json) {
        this.dashboard = dashboard;
        this.redis = redis;
        this.json = json;
    }

    /** the endpoint itself, for k6: GET /api/problems/r01/stats?mode=fixed */
    @GetMapping("/stats")
    public DashboardStats stats(@RequestParam(defaultValue = "fixed") String mode) {
        return Mode.parse(mode) == Mode.BROKEN ? dashboard.stats() : cached(new AtomicInteger(), new AtomicInteger()).stats();
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        if (m == Mode.FIXED) redis.delete(KEY);   // start cold, like right after a deploy
        AtomicInteger db = new AtomicInteger();
        AtomicInteger hits = new AtomicInteger();
        java.util.Queue<Double> hitMillis = new java.util.concurrent.ConcurrentLinkedQueue<>();
        Load.Result r = Load.run(REQUESTS, CONCURRENCY, i -> {
            if (m == Mode.BROKEN) {
                dashboard.stats();
                db.incrementAndGet();
            } else {
                java.util.concurrent.atomic.AtomicBoolean hit = new java.util.concurrent.atomic.AtomicBoolean();
                double t = Load.time(() -> hit.set(cached(db, hits).hit()));
                if (hit.get()) hitMillis.add(t);
            }
        });
        var metrics = new java.util.ArrayList<>(r.latencyMetrics());
        metrics.add(metric("Database aggregate runs", db.get() + " of " + REQUESTS));
        metrics.add(metric("Served from Redis", hits.get()));
        if (m == Mode.FIXED) {
            double[] sorted = hitMillis.stream().mapToDouble(Double::doubleValue).sorted().toArray();
            String hitP95 = sorted.length == 0 ? "—" : Load.ms(sorted[Math.max(0, (int) Math.ceil(0.95 * sorted.length) - 1)]);
            metrics.add(metric("p95 when served from Redis", hitP95));
        }
        String summary = m == Mode.BROKEN
                ? "Every request re-ran the same aggregates over 1M orders: " + db.get() + " database runs for one answer."
                : "Only " + db.get() + " of " + REQUESTS + " requests reached the database; the rest came from Redis (TTL "
                  + TTL.toSeconds() + " s)." + (db.get() > 1
                        ? " The first " + db.get() + " missed at the same moment: a small cache stampede (see P142), which is why the overall p95 still shows one slow wave." : "");
        return new LabRun("R01", m.id(), m == Mode.FIXED, summary, List.copyOf(metrics));
    }

    record Lookup(DashboardStats stats, boolean hit) {}

    /** cache-aside: read Redis, on a miss load from the DB and store with a TTL */
    private Lookup cached(AtomicInteger db, AtomicInteger hits) {
        String value = redis.opsForValue().get(KEY);
        try {
            if (value != null) {
                hits.incrementAndGet();
                return new Lookup(json.readValue(value, DashboardStats.class), true);
            }
            DashboardStats stats = dashboard.stats();
            db.incrementAndGet();
            redis.opsForValue().set(KEY, json.writeValueAsString(stats), TTL);
            return new Lookup(stats, false);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cache value is not valid JSON", e);
        }
    }
}
