package com.practiceprod.problems.r05;

import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * R05 · A double click or a retry creates two orders. 50 orders, each POSTed twice at the same time
 * with the same Idempotency-Key.
 * Broken: "check the DB, then insert": both requests see no row and both insert.
 * Fixed: claim the key in Redis with SET NX before doing the work; the second request is a replay.
 */
@RestController
@RequestMapping("/api/problems/r05")
public class R05IdempotencyController {

    static final int ORDERS = 50;
    static final long WORK_MILLIS = 20;   // validate + charge the card, between the check and the insert

    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;

    public R05IdempotencyController(JdbcTemplate jdbc, StringRedisTemplate redis) {
        this.jdbc = jdbc;
        this.redis = redis;
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        String run = "r05-" + Load.runId();
        AtomicInteger replays = new AtomicInteger();

        Load.Result r = Load.run(ORDERS * 2, 20, i -> {
            String key = run + ":" + (i / 2);   // tasks 2k and 2k+1 are the same order, sent twice
            if (m == Mode.BROKEN) createChecked(key, i, replays);
            else createIdempotent(key, i, replays);
        });

        Integer rows = jdbc.queryForObject("select count(*) from lab_r05_order where idem_key like ?", Integer.class, run + ":%");
        int created = rows == null ? 0 : rows;
        int duplicates = created - ORDERS;
        List<LabRun.Metric> metrics = List.of(
                metric("Orders placed", ORDERS + " (each POSTed twice at once)"),
                metric("Rows created", created),
                metric("Duplicate orders", duplicates),
                metric("Second request answered as a replay", replays.get()),
                metric("p95 latency", Load.ms(r.p95())));
        String summary = m == Mode.BROKEN
                ? "Both copies checked the table before either had inserted, so " + duplicates + " customers were charged twice."
                : "The first copy claimed the key in Redis (SET NX); the second got the stored answer. No duplicates.";
        return new LabRun("R05", m.id(), duplicates == 0, summary, metrics);
    }

    private void createChecked(String key, int i, AtomicInteger replays) {
        Integer existing = jdbc.queryForObject("select count(*) from lab_r05_order where idem_key = ?", Integer.class, key);
        if (existing != null && existing > 0) {
            replays.incrementAndGet();
            return;
        }
        Load.sleep(WORK_MILLIS);
        insert(key, i);
    }

    private void createIdempotent(String key, int i, AtomicInteger replays) {
        Boolean first = redis.opsForValue().setIfAbsent("lab:r05:" + key, "PENDING", Duration.ofHours(24));
        if (!Boolean.TRUE.equals(first)) {
            replays.incrementAndGet();   // a real API returns the stored response (or 409 while PENDING)
            return;
        }
        Load.sleep(WORK_MILLIS);
        Long id = insert(key, i);
        redis.opsForValue().set("lab:r05:" + key, "order:" + id, Duration.ofHours(24));
    }

    private Long insert(String key, int i) {
        return jdbc.queryForObject("insert into lab_r05_order (idem_key, customer_id, amount) values (?, ?, ?) returning id",
                Long.class, key, 1L + i / 2, new BigDecimal("499.00"));
    }
}
