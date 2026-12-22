package com.practiceprod.problems.r04;

import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.atomic.AtomicInteger;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * R04 · A scheduled job runs twice when there are two pods. The "nightly report" fires 5 times on 2 pods at once;
 * in schedule 3 the pod that holds the lock crashes before releasing it.
 * Broken: @Scheduled on every pod, no lock. Fixed: SET NX PX with a token, released only by its owner (Lua),
 * and a TTL so a crashed owner can't block the job forever. The 2 pods are simulated in this JVM.
 */
@RestController
@RequestMapping("/api/problems/r04")
public class R04SchedulerLockController {

    static final int SCHEDULES = 5;
    static final int PODS = 2;
    static final long JOB_MILLIS = 150;
    static final Duration LOCK_TTL = Duration.ofMillis(400);
    static final int CRASH_IN = 2;   // schedule 3 (0-based)

    static final RedisScript<Long> RELEASE = RedisScript.of("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;

    public R04SchedulerLockController(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        String lock = "lab:r04:lock:nightly-report:" + Load.runId();
        List<Integer> runsPerSchedule = new ArrayList<>();
        for (int s = 0; s < SCHEDULES; s++) {
            int schedule = s;
            AtomicInteger runs = new AtomicInteger();
            CyclicBarrier sameMoment = new CyclicBarrier(PODS);   // both pods' schedulers fire together
            Load.run(PODS, PODS, pod -> {
                await(sameMoment);
                if (m == Mode.BROKEN) {
                    runJob(runs);
                    return;
                }
                String token = UUID.randomUUID().toString();
                if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lock, token, LOCK_TTL))) {
                    runJob(runs);
                    if (schedule != CRASH_IN) redis.execute(RELEASE, List.of(lock), token);   // a crashed pod never releases
                }
            });
            runsPerSchedule.add(runs.get());
            Load.sleep(300);   // next schedule (after the TTL of a crashed owner has run out)
        }
        int total = runsPerSchedule.stream().mapToInt(Integer::intValue).sum();
        boolean afterCrash = runsPerSchedule.get(CRASH_IN + 1) >= 1;
        List<LabRun.Metric> metrics = new ArrayList<>(List.of(
                metric("Schedules", SCHEDULES + ", on " + PODS + " pods at the same moment"),
                metric("Job runs", total + " (should be " + SCHEDULES + ")"),
                metric("Runs per schedule", runsPerSchedule.toString().replaceAll("[\\[\\]]", "")),
                metric("Duplicate reports / emails", total - SCHEDULES)));
        if (m == Mode.FIXED) {
            metrics.add(metric("Lock TTL", LOCK_TTL.toMillis() + " ms"));
            metrics.add(metric("Lock owner crashed in schedule 3", afterCrash ? "lock expired, schedule 4 ran" : "schedule 4 was blocked"));
        }
        String summary = m == Mode.BROKEN
                ? "Both pods ran the job every time: " + total + " reports instead of " + SCHEDULES + "."
                : "Exactly one pod got the lock each time. The owner that crashed never released it, but the TTL freed it for the next run.";
        return new LabRun("R04", m.id(), total == SCHEDULES && (m == Mode.BROKEN || afterCrash), summary, metrics);
    }

    private static void runJob(AtomicInteger runs) {
        runs.incrementAndGet();
        Load.sleep(JOB_MILLIS);   // build the report, send the emails
    }

    private static void await(CyclicBarrier barrier) {
        try {
            barrier.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (BrokenBarrierException e) {
            throw new IllegalStateException(e);
        }
    }
}
