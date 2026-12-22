package com.practiceprod.problems.r11;

import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * R11 · Pods show different data after an update (P145). Two pods cache 20 prices locally; pod A changes all 20.
 * Broken: pod A evicts only its own cache, pod B keeps serving the old prices.
 * Fixed: pod A publishes "evict product X" on a Redis channel; every pod listens and evicts.
 * The 2 pods are simulated in this JVM; the messages really go through Redis pub/sub.
 */
@RestController
@RequestMapping("/api/problems/r11")
public class R11PubSubController implements AutoCloseable {

    static final int PRODUCTS = 20;
    static final int READS = 200;
    static final BigDecimal OLD = new BigDecimal("100.00");
    static final BigDecimal NEW = new BigDecimal("120.00");

    /** one pod: a local cache in front of the price table */
    final class Pod {
        final String name;
        final Map<Integer, BigDecimal> cache = new ConcurrentHashMap<>();

        Pod(String name) { this.name = name; }

        BigDecimal price(int id) {
            return cache.computeIfAbsent(id, k -> jdbc.queryForObject("select price from lab_r11_price where product_id = ?", BigDecimal.class, k));
        }
    }

    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;
    private final RedisMessageListenerContainer listeners;

    public R11PubSubController(JdbcTemplate jdbc, StringRedisTemplate redis, RedisConnectionFactory factory) {
        this.jdbc = jdbc;
        this.redis = redis;
        this.listeners = new RedisMessageListenerContainer();
        this.listeners.setConnectionFactory(factory);
        this.listeners.afterPropertiesSet();
        this.listeners.start();
    }

    @Override
    public void close() throws Exception { listeners.destroy(); }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        String channel = "lab:r11:evict:" + Load.runId();
        jdbc.update("delete from lab_r11_price");
        for (int id = 1; id <= PRODUCTS; id++) jdbc.update("insert into lab_r11_price (product_id, price) values (?, ?)", id, OLD);

        List<Pod> pods = List.of(new Pod("A"), new Pod("B"));
        for (Pod pod : pods) for (int id = 1; id <= PRODUCTS; id++) pod.price(id);   // both caches warm

        AtomicInteger received = new AtomicInteger();
        MessageListener listener = (message, pattern) -> {
            int id = Integer.parseInt(new String(message.getBody(), StandardCharsets.UTF_8));
            pods.forEach(p -> p.cache.remove(id));   // each pod's listener evicts its own copy
            received.incrementAndGet();
        };
        if (m == Mode.FIXED) {
            listeners.addMessageListener(listener, new ChannelTopic(channel));
            Load.sleep(300);   // subscribing is asynchronous
        }

        // pod A changes the prices and evicts its own cache (and in the fixed version tells everyone)
        Pod a = pods.get(0);
        for (int id = 1; id <= PRODUCTS; id++) {
            jdbc.update("update lab_r11_price set price = ? where product_id = ?", NEW, id);
            a.cache.remove(id);
            if (m == Mode.FIXED) redis.convertAndSend(channel, String.valueOf(id));
        }
        long start = System.nanoTime();
        if (m == Mode.FIXED) while (received.get() < PRODUCTS && System.nanoTime() - start < 2_000_000_000L) Load.sleep(2);
        double propagation = (System.nanoTime() - start) / 1e6;

        AtomicInteger stale = new AtomicInteger();
        Load.run(READS, 10, i -> {
            if (pods.get(i % 2).price(i % PRODUCTS + 1).compareTo(NEW) != 0) stale.incrementAndGet();
        });
        if (m == Mode.FIXED) listeners.removeMessageListener(listener);

        List<LabRun.Metric> metrics = List.of(
                metric("Pods", "2, each with a local cache"),
                metric("Prices changed (on pod A)", PRODUCTS + " (₹100 → ₹120)"),
                metric("Reads after the change", READS + ", half on each pod"),
                metric("Stale reads (old price)", stale.get()),
                metric("Evict messages received", m == Mode.BROKEN ? "— (none sent)" : received.get() + " of " + PRODUCTS),
                metric("Time for the evictions to reach the pods", m == Mode.BROKEN ? "—" : Load.ms(propagation)));
        String summary = m == Mode.BROKEN
                ? "Pod B never heard about the change: " + stale.get() + " of " + READS + " reads showed the old price, until its cache entries expire."
                : "Every evict went through Redis pub/sub to both pods in " + Load.ms(propagation) + ": no stale reads.";
        return new LabRun("R11", m.id(), stale.get() == 0, summary, metrics);
    }
}
