package com.practiceprod.problems.r03;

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
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * R03 · Users are logged out after a deploy or on another pod. 200 users log in on 2 pods (no sticky sessions),
 * pod 1 is redeployed, then every user makes the next request.
 * Broken: sessions in each pod's memory (HttpSession default). Fixed: sessions in Redis, which is what
 * spring-session-data-redis does (a hash per session with a TTL). The 2 pods are simulated in this JVM.
 */
@RestController
@RequestMapping("/api/problems/r03")
public class R03SessionController {

    static final int USERS = 200;
    static final Duration TIMEOUT = Duration.ofMinutes(30);

    private final StringRedisTemplate redis;

    public R03SessionController(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        String run = Load.runId();
        List<Map<String, Map<String, String>>> pods = List.of(new ConcurrentHashMap<>(), new ConcurrentHashMap<>());

        // 1. log in: the load balancer sends user i to pod i % 2
        Load.run(USERS, 20, i -> save(m, pods.get(i % 2), sessionId(run, i),
                Map.of("userId", String.valueOf(1000 + i), "cart", (i % 5 + 1) + " items")));
        // 2. deploy: pod 1 restarts, its memory is gone
        pods.get(0).clear();
        // 3. next request: any pod (no sticky sessions)
        AtomicInteger lost = new AtomicInteger();
        Random balancer = new Random(42);
        int[] nextPod = new int[USERS];
        for (int i = 0; i < USERS; i++) nextPod[i] = balancer.nextInt(2);
        Load.Result next = Load.run(USERS, 20, i -> {
            int pod = nextPod[i];
            if (load(m, pods.get(pod), sessionId(run, i)) == null) lost.incrementAndGet();
        });

        if (m == Mode.FIXED) {
            List<String> keys = new ArrayList<>();
            for (int i = 0; i < USERS; i++) keys.add(key(sessionId(run, i)));
            redis.delete(keys);   // lab clean-up; real sessions expire after the timeout
        }
        List<LabRun.Metric> metrics = List.of(
                metric("Users logged in", USERS),
                metric("Pods", m == Mode.BROKEN ? "2, sessions in each pod's memory" : "2, sessions in Redis"),
                metric("Deploy", "pod 1 restarted"),
                metric("Users logged out (session lost)", lost.get() + " of " + USERS),
                metric("p95 to read a session", Load.ms(next.p95())));
        String summary = m == Mode.BROKEN
                ? lost.get() + " users lost their login and cart: everyone whose session lived on the restarted pod, plus everyone the load balancer sent to the other pod."
                : "Every pod reads the same sessions from Redis, so a restart or another pod changes nothing: 0 users logged out.";
        return new LabRun("R03", m.id(), lost.get() == 0, summary, metrics);
    }

    private void save(Mode m, Map<String, Map<String, String>> pod, String id, Map<String, String> session) {
        if (m == Mode.BROKEN) {
            pod.put(id, session);
        } else {
            redis.opsForHash().putAll(key(id), session);
            redis.expire(key(id), TIMEOUT);
        }
    }

    private Map<String, String> load(Mode m, Map<String, Map<String, String>> pod, String id) {
        if (m == Mode.BROKEN) return pod.get(id);
        Map<Object, Object> entries = redis.opsForHash().entries(key(id));
        if (entries.isEmpty()) return null;
        Map<String, String> session = new java.util.HashMap<>();
        entries.forEach((k, v) -> session.put(String.valueOf(k), String.valueOf(v)));
        return session;
    }

    private static String sessionId(String run, int user) { return run + "-" + user; }

    private static String key(String sessionId) { return "lab:r03:session:" + sessionId; }
}
