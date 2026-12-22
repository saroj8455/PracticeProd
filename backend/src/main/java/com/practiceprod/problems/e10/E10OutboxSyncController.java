package com.practiceprod.problems.e10;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import com.practiceprod.problems.lab.search.Es;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * E10 · Search shows an old price. 100 products, each price changed twice (200 changes); every 10th Elasticsearch write fails.
 * Broken: dual write: commit to Postgres, then write Elasticsearch; a failed write is logged and lost.
 * Fixed: the change and an outbox row in one transaction; a relay publishes the outbox to Kafka (key = product id);
 * a consumer writes Elasticsearch with retries and external versions (E10Kafka).
 */
@RestController
@RequestMapping("/api/problems/e10")
public class E10OutboxSyncController {

    static final int PRODUCTS = 100;
    static final int ROUNDS = 2;
    static final long WAIT_MILLIS = 20_000;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Es es;
    private final E10Search search;
    private final E10Kafka consumer;
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper json;

    public E10OutboxSyncController(JdbcTemplate jdbc, TransactionTemplate tx, Es es, E10Search search, E10Kafka consumer,
                                   KafkaTemplate<String, String> kafka, ObjectMapper json) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.es = es;
        this.search = search;
        this.consumer = consumer;
        this.kafka = kafka;
        this.json = json;
    }

    @PostMapping("/run")
    public synchronized LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        reset();
        int changes = PRODUCTS * ROUNDS;
        int[] lost = {0};
        boolean caughtUp = true;
        double millis;
        double committed = 0;
        if (m == Mode.BROKEN) {
            millis = Load.time(() -> forEachChange((id, price) -> {
                tx.executeWithoutResult(s -> jdbc.update("update lab_e10_product set price = ?, updated_at = now() where id = ?", price, id));
                try {
                    search.write(id, price, null);
                } catch (RuntimeException e) {
                    lost[0]++;              // "log and carry on": the database has the new price, search doesn't
                }
            }));
        } else {
            long start = System.nanoTime();
            forEachChange((id, price) -> tx.executeWithoutResult(s -> {
                jdbc.update("update lab_e10_product set price = ?, updated_at = now() where id = ?", price, id);
                jdbc.update("insert into lab_e10_outbox (product_id, price) values (?, ?)", id, price);
            }));
            committed = (System.nanoTime() - start) / 1e6;
            relay();
            caughtUp = waitForConsumer(changes);
            millis = (System.nanoTime() - start) / 1e6;
        }
        es.call("POST", "/" + E10Search.INDEX + "/_refresh", null);
        List<String> mismatches = compare();

        List<LabRun.Metric> metrics = new ArrayList<>();
        metrics.add(metric("Price changes", Load.num(changes) + " (" + PRODUCTS + " products × " + ROUNDS + ")"));
        metrics.add(metric("Elasticsearch writes that failed", Load.num(search.failures())));
        metrics.add(metric(m == Mode.BROKEN ? "Changes lost" : "Retried by the consumer", Load.num(m == Mode.BROKEN ? lost[0] : consumer.retries())));
        metrics.add(metric("Products where search ≠ database", Load.num(mismatches.size())));
        if (!mismatches.isEmpty()) metrics.add(metric("For example", mismatches.get(0)));
        if (m == Mode.FIXED) {
            metrics.add(metric("Changes committed (with outbox rows)", Load.ms(committed)));
            metrics.add(metric("Search up to date after", Load.ms(millis)));
        } else {
            metrics.add(metric("Time", Load.ms(millis)));
        }
        String summary = m == Mode.BROKEN
                ? search.failures() + " Elasticsearch writes failed after the database had committed: " + mismatches.size()
                  + " products show an old price in search (a later change healed the rest)."
                : caughtUp
                  ? "Every change went through the outbox and Kafka; failed writes were retried, so search matches the database."
                  : "The consumer didn't catch up within " + WAIT_MILLIS / 1000 + " s: is Kafka running?";
        return new LabRun("E10", m.id(), m == Mode.FIXED && caughtUp && mismatches.isEmpty(), summary, metrics);
    }

    private interface Change { void apply(long id, BigDecimal price); }

    /** round 1 sets 1,100 + id, round 2 sets 1,200 + id */
    private static void forEachChange(Change change) {
        for (int round = 1; round <= ROUNDS; round++) {
            for (long id = 1; id <= PRODUCTS; id++) change.apply(id, BigDecimal.valueOf(1000 + 100L * round + id).setScale(2));
        }
    }

    /** same start for both sides: every product at ₹1,000 in Postgres and in Elasticsearch (version 0) */
    private void reset() {
        jdbc.update("delete from lab_e10_product");
        jdbc.update("delete from lab_e10_outbox");
        jdbc.update("insert into lab_e10_product (id, price) select g, 1000.00 from generate_series(1, ?) g", PRODUCTS);
        if (es.exists("/" + E10Search.INDEX)) es.call("DELETE", "/" + E10Search.INDEX, null);
        es.call("PUT", "/" + E10Search.INDEX, """
                {"settings": {"number_of_shards": 1, "number_of_replicas": 0},
                 "mappings": {"dynamic": "strict", "properties": {"id": {"type": "long"}, "price": {"type": "scaled_float", "scaling_factor": 100}}}}
                """);
        StringBuilder ndjson = new StringBuilder();
        for (long id = 1; id <= PRODUCTS; id++) {
            ndjson.append("{\"index\":{\"_index\":\"").append(E10Search.INDEX).append("\",\"_id\":\"").append(id)
                  .append("\",\"version\":0,\"version_type\":\"external\"}}\n")
                  .append("{\"id\":").append(id).append(",\"price\":1000.00}\n");
        }
        if (es.bulk(ndjson.toString()).path("errors").asBoolean()) throw new IllegalStateException("E10: initial bulk failed");
        search.resetFaults();
        consumer.resetCounters();
    }

    /** the relay: publish the NEW outbox rows in order, mark them SENT once Kafka has them */
    private void relay() {
        List<Map<String, Object>> rows = jdbc.queryForList("select id, product_id, price from lab_e10_outbox where status = 'NEW' order by id");
        List<CompletableFuture<?>> sent = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            ObjectNode event = json.createObjectNode();
            event.put("outboxId", ((Number) row.get("id")).longValue())
                 .put("productId", ((Number) row.get("product_id")).longValue())
                 .put("price", (BigDecimal) row.get("price"));
            sent.add(kafka.send(E10Kafka.TOPIC, String.valueOf(row.get("product_id")), event.toString()));
        }
        try {
            CompletableFuture.allOf(sent.toArray(CompletableFuture[]::new)).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Kafka didn't accept the events: " + e.getMessage());
        }
        jdbc.update("update lab_e10_outbox set status = 'SENT', sent_at = now() where status = 'NEW'");
    }

    private boolean waitForConsumer(int events) {
        long deadline = System.currentTimeMillis() + WAIT_MILLIS;
        while (consumer.handled() < events) {
            if (System.currentTimeMillis() > deadline) return false;
            Load.sleep(50);
        }
        return true;
    }

    private static String rupees(BigDecimal price) {
        if (price == null) return "missing";
        java.text.NumberFormat f = java.text.NumberFormat.getNumberInstance(java.util.Locale.forLanguageTag("en-IN"));
        f.setMinimumFractionDigits(2);
        f.setMaximumFractionDigits(2);
        return "₹" + f.format(price);
    }

    /** products whose price in Elasticsearch differs from Postgres */
    private List<String> compare() {
        Map<Long, BigDecimal> db = new HashMap<>();
        jdbc.query("select id, price from lab_e10_product", rs -> { db.put(rs.getLong(1), rs.getBigDecimal(2)); });
        StringBuilder ids = new StringBuilder();
        for (long id = 1; id <= PRODUCTS; id++) ids.append(id == 1 ? "" : ",").append('"').append(id).append('"');
        JsonNode docs = es.call("POST", "/" + E10Search.INDEX + "/_mget", "{\"ids\":[" + ids + "]}").path("docs");
        List<String> mismatches = new ArrayList<>();
        for (JsonNode doc : docs) {
            long id = doc.path("_id").asLong();
            BigDecimal inSearch = doc.path("_source").path("price").decimalValue();
            BigDecimal inDb = db.get(id);
            if (inDb == null || inDb.compareTo(inSearch) != 0) {
                mismatches.add("product " + id + ": database " + rupees(inDb) + ", search " + rupees(inSearch));
            }
        }
        return mismatches;
    }
}
