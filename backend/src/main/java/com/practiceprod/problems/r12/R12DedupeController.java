package com.practiceprod.problems.r12;

import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * R12 · The same event is processed twice. 100 "order paid" events, each delivered 3 times (at-least-once:
 * a consumer restart, a rebalance, a webhook retry), handled by 15 consumer threads.
 * Broken: every delivery sends the email. Fixed: claim the event id with SET NX + TTL first; repeats are skipped.
 */
@RestController
@RequestMapping("/api/problems/r12")
public class R12DedupeController {

    static final int EVENTS = 100;
    static final int DELIVERIES = 3;
    static final Duration REMEMBER = Duration.ofMinutes(10);   // production: longer than the longest redelivery (e.g. 3 days)

    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;

    public R12DedupeController(JdbcTemplate jdbc, StringRedisTemplate redis) {
        this.jdbc = jdbc;
        this.redis = redis;
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        String run = "r12-" + Load.runId();
        AtomicInteger skipped = new AtomicInteger();
        Load.Result r = Load.run(EVENTS * DELIVERIES, 15, i -> {
            int event = i % EVENTS;   // delivery 1 of every event, then delivery 2 of every event, ...
            if (m == Mode.FIXED && !Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("lab:r12:seen:" + run + ":" + event, "1", REMEMBER))) {
                skipped.incrementAndGet();
                return;
            }
            jdbc.update("insert into lab_r12_effect (run_id, event_id) values (?, ?)", run, event);   // "send the email"
        });
        Integer effects = jdbc.queryForObject("select count(*) from lab_r12_effect where run_id = ?", Integer.class, run);
        int sent = effects == null ? 0 : effects;
        List<LabRun.Metric> metrics = List.of(
                metric("Events", EVENTS),
                metric("Deliveries", EVENTS * DELIVERIES + " (each event " + DELIVERIES + " times)"),
                metric("Emails sent", sent),
                metric("Duplicate emails", sent - EVENTS),
                metric("Repeats skipped", skipped.get()),
                metric("p95 per message", Load.ms(r.p95())));
        String summary = m == Mode.BROKEN
                ? "Each redelivery ran the side effect again: customers got " + sent + " emails for " + EVENTS + " payments."
                : "The first delivery claims the event id in Redis; the " + skipped.get() + " repeats are skipped. One email per payment.";
        return new LabRun("R12", m.id(), sent == EVENTS, summary, metrics);
    }
}
