package com.practiceprod.problems.lab;

import com.fasterxml.jackson.databind.JsonNode;
import com.practiceprod.problems.lab.search.Es;
import com.practiceprod.problems.lab.search.OrdersSetup;
import com.practiceprod.problems.lab.search.SearchSetup;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Properties;

/** Lab page header: is Redis up, is Elasticsearch up, is the search catalogue loaded. */
@RestController
@RequestMapping("/api/problems/lab")
public class LabStatusController {

    public record Status(Service redis, Service elasticsearch, Catalog catalog, Orders orders) {}

    public record Service(boolean up, String version, String detail) {}

    public record Catalog(long rows, long indexed, SearchSetup.Progress setup) {}

    /** E06-E08: orders and audit events indexed */
    public record Orders(long orders, long audit, SearchSetup.Progress setup) {}

    private final StringRedisTemplate redis;
    private final Es es;
    private final JdbcTemplate jdbc;
    private final SearchSetup setup;
    private final OrdersSetup ordersSetup;

    public LabStatusController(StringRedisTemplate redis, Es es, JdbcTemplate jdbc, SearchSetup setup, OrdersSetup ordersSetup) {
        this.redis = redis;
        this.es = es;
        this.jdbc = jdbc;
        this.setup = setup;
        this.ordersSetup = ordersSetup;
    }

    @GetMapping("/status")
    public Status status() {
        String esVersion = es.version();
        long indexed = esVersion == null ? 0 : count(Es.ALIAS);
        long orders = esVersion == null ? 0 : count(OrdersSetup.ORDERS);
        long audit = esVersion == null ? 0 : count(OrdersSetup.AUDIT);
        Long rows = jdbc.queryForObject("select count(*) from lab_catalog_product", Long.class);
        return new Status(redisStatus(),
                new Service(esVersion != null, esVersion, esVersion == null ? "docker compose --profile search up -d elasticsearch" : null),
                new Catalog(rows == null ? 0 : rows, indexed, setup.progress()),
                new Orders(orders, audit, ordersSetup.progress()));
    }

    /** E06-E08: index the orders (customer + products embedded) and generated audit events (background; poll /status) */
    @PostMapping("/orders/setup")
    public SearchSetup.Progress setupOrders() {
        return ordersSetup.start();
    }

    private long count(String index) {
        if (!es.exists("/" + index)) return 0;
        JsonNode count = es.call("GET", "/" + index + "/_count", null);
        return count.path("count").asLong();
    }

    /** E14 + catalogue: generate the products and bulk-index them (background; poll /status) */
    @PostMapping("/search/setup")
    public SearchSetup.Progress setupSearch(@RequestParam(defaultValue = "" + SearchSetup.DEFAULT_SIZE) int size) {
        if (size < 1000 || size > 500_000) throw new com.practiceprod.common.error.BadRequestException("size must be 1,000 to 500,000");
        return setup.start(size);
    }

    private Service redisStatus() {
        try {
            Properties info = redis.execute((RedisCallback<Properties>) c -> c.serverCommands().info("memory"));
            Properties server = redis.execute((RedisCallback<Properties>) c -> c.serverCommands().info("server"));
            return new Service(true, server == null ? null : server.getProperty("redis_version"),
                    info == null ? null : "memory used " + info.getProperty("used_memory_human"));
        } catch (RuntimeException e) {
            return new Service(false, null, "Redis can't be reached: " + e.getMessage());
        }
    }
}
