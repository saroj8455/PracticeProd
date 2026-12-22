package com.practiceprod.problems.r02;

import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * R02 · One client floods the API. Limit: 100 requests per minute per client, 3 pods behind a load balancer.
 * Broken: each pod counts in its own memory, so the client gets 3x the limit.
 * Fixed: one counter per client and window in Redis (INCR + EXPIRE), shared by all pods.
 */
@RestController
@RequestMapping("/api/problems/r02")
public class R02RateLimitController {

    static final int LIMIT = 100;
    static final int PODS = 3;
    static final int REQUESTS = 500;   // every 10th request is a normal user, the rest is the noisy client
    static final int NORMAL_USERS = 5;

    private final StringRedisTemplate redis;

    public R02RateLimitController(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        String window = Load.runId();   // a fresh one-minute window for this run
        List<Map<String, AtomicInteger>> podMemory = new ArrayList<>();
        for (int p = 0; p < PODS; p++) podMemory.add(new ConcurrentHashMap<>());
        AtomicInteger noisyAllowed = new AtomicInteger(), noisyRejected = new AtomicInteger();
        AtomicInteger normalAllowed = new AtomicInteger(), normalTotal = new AtomicInteger();

        Load.Result r = Load.run(REQUESTS, 10, i -> {
            boolean normal = i % 10 == 0;
            String client = normal ? "user-" + (i / 10) % NORMAL_USERS : "noisy-script";
            int pod = i % PODS;   // round-robin load balancer
            boolean allowed = m == Mode.BROKEN ? allowLocal(podMemory.get(pod), client) : allowShared(window, client);
            if (normal) {
                normalTotal.incrementAndGet();
                if (allowed) normalAllowed.incrementAndGet();
            } else if (allowed) noisyAllowed.incrementAndGet();
            else noisyRejected.incrementAndGet();
        });

        boolean ok = noisyAllowed.get() <= LIMIT;
        List<LabRun.Metric> metrics = List.of(
                metric("Limit per client", LIMIT + " / minute"),
                metric("Pods", PODS + (m == Mode.BROKEN ? ", each counts alone" : ", one Redis counter")),
                metric("Noisy client: allowed", noisyAllowed.get() + " of " + (REQUESTS - normalTotal.get())),
                metric("Noisy client: rejected (429)", noisyRejected.get()),
                metric("Normal users: allowed", normalAllowed.get() + " of " + normalTotal.get()),
                metric("p95 per limit check", Load.ms(r.p95())));
        String summary = m == Mode.BROKEN
                ? "Each pod only saw a third of the traffic, so the noisy client got " + noisyAllowed.get()
                  + " requests through: " + noisyAllowed.get() / LIMIT + "x the limit."
                : "One shared counter in Redis: the noisy client got exactly " + noisyAllowed.get()
                  + " through, normal users weren't affected.";
        return new LabRun("R02", m.id(), ok, summary, metrics);
    }

    private static boolean allowLocal(Map<String, AtomicInteger> memory, String client) {
        return memory.computeIfAbsent(client, k -> new AtomicInteger()).incrementAndGet() <= LIMIT;
    }

    /** fixed window: INCR, and set the expiry on the first request of the window */
    private boolean allowShared(String window, String client) {
        String key = "lab:r02:" + window + ":" + client;
        Long n = redis.opsForValue().increment(key);
        if (n != null && n == 1) redis.expire(key, Duration.ofMinutes(1));
        return n != null && n <= LIMIT;
    }
}
