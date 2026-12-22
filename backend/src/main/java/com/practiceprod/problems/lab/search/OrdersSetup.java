package com.practiceprod.problems.lab.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import javax.sql.DataSource;
import java.time.OffsetDateTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.LongConsumer;

/**
 * One-time setup for E06, E07 and E08 (background, the Lab page polls the progress):
 * 1. generates 3,00,000 readable audit events in Postgres (lab_audit_event, last 90 days)
 * 2. indexes them into "lab-audit" (E07: date field + text)
 * 3. indexes every order of the base seed into "lab-orders", one document per order with the customer and the
 *    product names embedded (E06: denormalised; E08: date histogram over createdAt)
 */
@Slf4j
@Service
public class OrdersSetup {

    public static final String ORDERS = "lab-orders";
    public static final String AUDIT = "lab-audit";
    public static final int AUDIT_ROWS = 300_000;
    /** orders in E07's audit text: 1..20,000, so "order 42" has a few events and "order 420"..."order 429" exist too */
    public static final int AUDIT_ORDERS = 20_000;
    static final int BATCH = 5_000;

    private final JdbcTemplate jdbc;
    private final JdbcTemplate streaming;   // own template: fetch size 5k, so 1M rows stream through a cursor
    private final TransactionTemplate tx;
    private final Es es;
    private final ObjectMapper json;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "lab-orders-setup"));
    private volatile SearchSetup.Progress progress = SearchSetup.Progress.idle();

    public OrdersSetup(JdbcTemplate jdbc, DataSource dataSource, TransactionTemplate tx, Es es, ObjectMapper json) {
        this.jdbc = jdbc;
        this.streaming = new JdbcTemplate(dataSource);
        this.streaming.setFetchSize(BATCH);
        this.tx = tx;
        this.es = es;
        this.json = json;
    }

    public SearchSetup.Progress progress() { return progress; }

    /** 409 with a hint when E06-E08 run before the setup */
    public void requireIndex(String index) {
        if (!es.exists("/" + index) || "running".equals(progress.state())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Set up the orders data first (button on the Lab page)");
        }
    }

    public synchronized SearchSetup.Progress start() {
        if ("running".equals(progress.state())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Setup is already running");
        if (es.version() == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, Es.START_HINT);
        Long orders = jdbc.queryForObject("select count(*) from orders", Long.class);
        long total = AUDIT_ROWS + (orders == null ? 0 : orders);
        progress = new SearchSetup.Progress("running", "Writing audit events to Postgres", 0, total, null, null);
        worker.submit(() -> run(total));
        return progress;
    }

    private void run(long total) {
        long started = System.nanoTime();
        try {
            writeAudit();
            createIndex(AUDIT, auditMapping());
            indexAudit(done -> progress = new SearchSetup.Progress("running", "Indexing audit events", done, total, null, null));
            finish(AUDIT);
            createIndex(ORDERS, ordersMapping());
            indexOrders(done -> progress = new SearchSetup.Progress("running", "Indexing orders (customer + products embedded)",
                    AUDIT_ROWS + done, total, null, null));
            finish(ORDERS);
            double seconds = Math.round((System.nanoTime() - started) / 1e8) / 10.0;
            progress = new SearchSetup.Progress("done", "Ready", total, total, null, seconds);
            log.info("Lab orders setup: {} documents in {} s", total, seconds);
        } catch (RuntimeException e) {
            log.warn("Lab orders setup failed", e);
            progress = new SearchSetup.Progress("failed", progress.phase(), progress.done(), total, e.getMessage(), null);
        }
    }

    /** E07's source table: deterministic text, spread over the last 90 days (newest first) */
    private void writeAudit() {
        jdbc.execute("truncate lab_audit_event");
        jdbc.update("""
                with s as (select g, 1 + (g::bigint * 15761) % ? as o, (g / 7) % 6 as k from generate_series(1, ?) g)
                insert into lab_audit_event (id, created_at, entity_type, entity_id, action, created_by, details)
                select g, now() - interval '90 days' * g / ?, 'order', o,
                       (array['CREATED','STATUS_CHANGED','PAYMENT_CAPTURED','ADDRESS_CHANGED','REFUND_REQUESTED','INVOICE_SENT'])[k + 1],
                       case when k in (3, 4) then 'support-' || (g % 25 + 1) else 'system' end,
                       case k when 0 then 'Order ' || o || ' created by customer ' || (1 + g % 100000)
                              when 1 then 'Order ' || o || ' status changed from PAID to SHIPPED'
                              when 2 then 'Payment for order ' || o || ' captured: Rs ' || (100 + g % 9000) || '.00'
                              when 3 then 'Shipping address of order ' || o || ' updated by support agent ' || (g % 25 + 1)
                              when 4 then 'Refund requested for order ' || o || ' (reason: damaged item)'
                              else 'Invoice sent for order ' || o end
                from s
                """, AUDIT_ORDERS, AUDIT_ROWS, AUDIT_ROWS);
        jdbc.execute("analyze lab_audit_event");
    }

    private void indexAudit(LongConsumer onBatch) {
        Bulk bulk = new Bulk(AUDIT, onBatch);
        tx.executeWithoutResult(s -> streaming.query(
                "select id, created_at, entity_type, entity_id, action, created_by, details from lab_audit_event", rs -> {
                    ObjectNode doc = json.createObjectNode();
                    doc.put("createdAt", rs.getObject(2, OffsetDateTime.class).toString())
                       .put("entityType", rs.getString(3)).put("entityId", rs.getLong(4)).put("action", rs.getString(5))
                       .put("createdBy", rs.getString(6)).put("details", rs.getString(7));
                    bulk.add(rs.getLong(1), doc);
                }));
        bulk.flush();
    }

    /** E06: the 4-table join runs once here, so the search never has to */
    private void indexOrders(LongConsumer onBatch) {
        Bulk bulk = new Bulk(ORDERS, onBatch);
        tx.executeWithoutResult(s -> streaming.query("""
                select o.id, o.status, o.total, o.created_at, c.first_name || ' ' || c.last_name, c.city,
                       array_agg(p.name order by oi.id) filter (where p.name is not null)
                from orders o
                join customer c on c.id = o.customer_id
                left join order_item oi on oi.order_id = o.id
                left join product p on p.id = oi.product_id
                group by o.id, c.id
                """, rs -> {
            ObjectNode doc = json.createObjectNode();
            doc.put("orderId", rs.getLong(1)).put("status", rs.getString(2)).put("total", rs.getBigDecimal(3))
               .put("createdAt", rs.getObject(4, OffsetDateTime.class).toString());
            doc.putObject("customer").put("name", rs.getString(5)).put("city", rs.getString(6));
            var items = doc.putArray("items");
            java.sql.Array names = rs.getArray(7);
            if (names != null) for (Object name : (Object[]) names.getArray()) items.addObject().put("product", (String) name);
            bulk.add(rs.getLong(1), doc);
        }));
        bulk.flush();
    }

    private void createIndex(String index, ObjectNode mappings) {
        if (es.exists("/" + index)) es.call("DELETE", "/" + index, null);
        ObjectNode body = json.createObjectNode();
        body.putObject("settings").put("number_of_shards", 1).put("number_of_replicas", 0).put("refresh_interval", "-1");
        body.set("mappings", mappings);
        es.call("PUT", "/" + index, body.toString());
    }

    private void finish(String index) {
        es.call("PUT", "/" + index + "/_settings", "{\"index\":{\"refresh_interval\":\"1s\"}}");
        es.call("POST", "/" + index + "/_refresh", null);
    }

    private ObjectNode auditMapping() {
        ObjectNode m = json.createObjectNode().put("dynamic", "strict");
        ObjectNode p = m.putObject("properties");
        p.putObject("createdAt").put("type", "date");
        p.putObject("entityType").put("type", "keyword");
        p.putObject("entityId").put("type", "long");
        p.putObject("action").put("type", "keyword");
        p.putObject("createdBy").put("type", "keyword");
        p.putObject("details").put("type", "text");
        return m;
    }

    private ObjectNode ordersMapping() {
        ObjectNode m = json.createObjectNode().put("dynamic", "strict");
        ObjectNode p = m.putObject("properties");
        p.putObject("orderId").put("type", "long");
        p.putObject("status").put("type", "keyword");
        p.putObject("total").put("type", "scaled_float").put("scaling_factor", 100);
        p.putObject("createdAt").put("type", "date");
        ObjectNode customer = p.putObject("customer").putObject("properties");
        customer.putObject("name").put("type", "text");
        customer.putObject("city").put("type", "text");
        p.putObject("items").putObject("properties").putObject("product").put("type", "text");
        return m;
    }

    /** collects documents and sends them as _bulk requests of 5,000 */
    private final class Bulk {
        private final String index;
        private final LongConsumer onBatch;
        private final StringBuilder ndjson = new StringBuilder();
        private int inBatch;
        private long done;

        Bulk(String index, LongConsumer onBatch) {
            this.index = index;
            this.onBatch = onBatch;
        }

        void add(long id, ObjectNode doc) {
            ndjson.append("{\"index\":{\"_index\":\"").append(index).append("\",\"_id\":\"").append(id).append("\"}}\n")
                  .append(doc).append('\n');
            if (++inBatch == BATCH) flush();
        }

        void flush() {
            if (inBatch == 0) return;
            JsonNode result = es.bulk(ndjson.toString());
            if (result.path("errors").asBoolean()) {
                throw new IllegalStateException("bulk indexing reported errors: " + result.path("items").path(0));
            }
            done += inBatch;
            inBatch = 0;
            ndjson.setLength(0);
            onBatch.accept(done);
        }
    }
}
