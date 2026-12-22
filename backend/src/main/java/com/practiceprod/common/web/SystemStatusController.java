package com.practiceprod.common.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.DescribeClusterResult;
import org.elasticsearch.client.Request;
import org.elasticsearch.client.RestClient;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * System page: is each backing service reachable from the backend, which version, and how long the check took.
 * Elasticsearch is optional (compose profile "search"): when it's down the page shows how to start it, not an outage.
 */
@RestController
@RequestMapping("/api/system")
public class SystemStatusController {

    static final String ES_HINT = "docker compose --profile search up -d elasticsearch";

    /** @param detail one line: memory, size, health... or why it failed */
    public record Service(String name, boolean up, boolean optional, String version, String detail, long millis) {}

    private record Check(String version, String detail) {}

    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;
    private final KafkaAdmin kafkaAdmin;
    private final RestClient elasticsearch;
    private final ObjectMapper json;

    public SystemStatusController(JdbcTemplate jdbc, StringRedisTemplate redis, KafkaAdmin kafkaAdmin,
                                  RestClient elasticsearch, ObjectMapper json) {
        this.jdbc = jdbc;
        this.redis = redis;
        this.kafkaAdmin = kafkaAdmin;
        this.elasticsearch = elasticsearch;
        this.json = json;
    }

    static final int TIMEOUT_SECONDS = 5;

    /**
     * The four checks run at the same time, and each gets at most 5 s: a service that is down never makes the page wait
     * for its client's own timeout (Hikari 30 s, Lettuce 60 s).
     */
    @GetMapping("/services")
    public List<Service> services() {
        var checks = List.of(
                async("PostgreSQL", false, this::postgres),
                async("Redis", false, this::redis),
                async("Kafka", false, this::kafka),
                async("Elasticsearch", true, this::elasticsearch));
        return checks.stream().map(CompletableFuture::join).toList();
    }

    private CompletableFuture<Service> async(String name, boolean optional, Supplier<Check> probe) {
        Service noAnswer = new Service(name, false, optional, null, "No answer within " + TIMEOUT_SECONDS + " s", TIMEOUT_SECONDS * 1000L);
        return CompletableFuture.supplyAsync(() -> check(name, optional, probe))
                .completeOnTimeout(noAnswer, TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    private Service check(String name, boolean optional, Supplier<Check> probe) {
        long start = System.nanoTime();
        try {
            Check c = probe.get();
            return new Service(name, true, optional, c.version(), c.detail(), elapsed(start));
        } catch (RuntimeException e) {
            String why = optional ? "Not running. Start it with: " + ES_HINT : rootMessage(e);
            return new Service(name, false, optional, null, why, elapsed(start));
        }
    }

    private Check postgres() {
        String version = jdbc.queryForObject("show server_version", String.class);
        String size = jdbc.queryForObject("select pg_size_pretty(pg_database_size(current_database()))", String.class);
        Integer connections = jdbc.queryForObject("select count(*)::int from pg_stat_activity where datname = current_database()", Integer.class);
        return new Check(version, "database " + size + " · " + connections + " connections");
    }

    private Check redis() {
        Properties server = redis.execute((RedisCallback<Properties>) c -> c.serverCommands().info("server"));
        Properties memory = redis.execute((RedisCallback<Properties>) c -> c.serverCommands().info("memory"));
        Long keys = redis.execute((RedisCallback<Long>) c -> c.serverCommands().dbSize());
        return new Check(server == null ? null : server.getProperty("redis_version"),
                (memory == null ? "" : "memory " + memory.getProperty("used_memory_human") + " · ") + keys + " keys");
    }

    private Check kafka() {
        Map<String, Object> config = new HashMap<>(kafkaAdmin.getConfigurationProperties());
        config.put(AdminClientConfig.REQUEST_TIMEOUT_MS_CONFIG, 3000);
        config.put(AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, 3000);
        try (AdminClient admin = AdminClient.create(config)) {
            DescribeClusterResult cluster = admin.describeCluster();
            int brokers = cluster.nodes().get(3, TimeUnit.SECONDS).size();
            int topics = admin.listTopics().names().get(3, TimeUnit.SECONDS).size();
            return new Check(null, brokers + (brokers == 1 ? " broker" : " brokers") + " · " + topics + (topics == 1 ? " topic" : " topics"));
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalStateException("Kafka can't be reached", e);
        }
    }

    private Check elasticsearch() {
        JsonNode root = esGet("/");
        JsonNode health = esGet("/_cluster/health");
        return new Check(root.path("version").path("number").asText(null),
                "cluster " + health.path("status").asText() + " · " + health.path("active_shards").asInt() + " shards");
    }

    private JsonNode esGet(String path) {
        try {
            var response = elasticsearch.performRequest(new Request("GET", path));
            try (InputStream in = response.getEntity().getContent()) {
                return json.readTree(in);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Elasticsearch can't be reached", e);
        }
    }

    private static long elapsed(long start) {
        return Math.round((System.nanoTime() - start) / 1e6);
    }

    private static String rootMessage(Throwable e) {
        String top = e.getMessage();
        Throwable t = e;
        while (t.getCause() != null) t = t.getCause();
        return t == e || t.getMessage() == null ? top : top + ": " + t.getMessage();
    }
}
