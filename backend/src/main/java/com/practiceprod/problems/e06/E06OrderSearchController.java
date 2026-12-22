package com.practiceprod.problems.e06;

import com.fasterxml.jackson.databind.JsonNode;
import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import com.practiceprod.problems.lab.search.Es;
import com.practiceprod.problems.lab.search.OrdersSetup;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * E06 · Support can't search orders by customer, city or product. Two support searches over the 1M seeded orders.
 * Broken: orders + customer + order_item + product joined and grouped, every word ILIKE'd (full scan every time).
 * Fixed: one document per order with the customer and product names embedded (lab-orders), multi_match cross_fields.
 */
@RestController
@RequestMapping("/api/problems/e06")
public class E06OrderSearchController {

    /** what a support agent types: every word must appear in the customer name, the city or a product name */
    static final List<String> QUERIES = List.of("diya chennai kettle", "kabir nair bhubaneswar headphones");
    static final int FIXED_REPEATS = 5;

    record Found(long total, List<String> top, double millis) {}

    private final JdbcTemplate jdbc;
    private final Es es;
    private final OrdersSetup setup;

    public E06OrderSearchController(JdbcTemplate jdbc, Es es, OrdersSetup setup) {
        this.jdbc = jdbc;
        this.es = es;
        this.setup = setup;
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        if (m == Mode.FIXED) setup.requireIndex(OrdersSetup.ORDERS);
        List<LabRun.Metric> metrics = new ArrayList<>();
        double slowest = 0;
        String topMatch = null;
        // one after the other: two of these at once exhaust the Postgres container's 64 MB /dev/shm (parallel hash)
        for (String q : QUERIES) {
            Found f = m == Mode.BROKEN ? sql(q) : elasticsearch(q);
            slowest = Math.max(slowest, f.millis());
            metrics.add(metric("“" + q + "”", Load.num(f.total()) + " orders · " + Load.ms(f.millis())));
            if (topMatch == null && !f.top().isEmpty()) topMatch = f.top().get(0);
        }
        metrics.add(metric("Newest match", topMatch == null ? "none" : topMatch));
        metrics.add(metric("Work per search", m == Mode.BROKEN ? "4-table join + GROUP BY over 2.5M items" : "one query on one index"));
        String summary = m == Mode.BROKEN
                ? "Every search joins 4 tables and checks every order with ILIKE: " + Load.ms(slowest) + " for one search."
                : "The join ran once, at indexing time. Each search reads one document per order: " + Load.ms(slowest) + " (median of " + FIXED_REPEATS + ").";
        return new LabRun("E06", m.id(), m == Mode.FIXED, summary, metrics);
    }

    private Found sql(String q) {
        String[] patterns = Arrays.stream(words(q)).map(w -> "%" + w + "%").toArray(String[]::new);
        long[] total = {0};
        List<String> top = new ArrayList<>();
        double millis = Load.time(() -> jdbc.query("""
                select o.id, c.first_name || ' ' || c.last_name as customer, c.city, count(*) over () as total
                from orders o
                join customer c on c.id = o.customer_id
                join order_item oi on oi.order_id = o.id
                join product p on p.id = oi.product_id
                group by o.id, c.id
                having concat_ws(' ', c.first_name, c.last_name, c.city, string_agg(p.name, ' ')) ilike all (?)
                order by o.created_at desc, o.id desc
                limit 10
                """, ps -> ps.setArray(1, ps.getConnection().createArrayOf("text", patterns)), rs -> {
            total[0] = rs.getLong("total");
            top.add(row(rs.getLong("id"), rs.getString("customer"), rs.getString("city")));
        }));
        return new Found(total[0], top, millis);
    }

    private Found elasticsearch(String q) {
        String body = """
                {"track_total_hits": true, "size": 10, "_source": ["orderId", "customer"],
                 "sort": [{"createdAt": "desc"}, {"orderId": "desc"}],
                 "query": {"multi_match": {"query": %s, "type": "cross_fields", "operator": "and",
                           "fields": ["customer.name", "customer.city", "items.product"]}}}
                """.formatted(es.quote(q));
        JsonNode[] result = new JsonNode[1];
        double millis = Load.median(FIXED_REPEATS, () -> result[0] = es.call("POST", "/" + OrdersSetup.ORDERS + "/_search", body));
        List<String> top = new ArrayList<>();
        for (JsonNode hit : result[0].path("hits").path("hits")) {
            JsonNode s = hit.path("_source");
            top.add(row(s.path("orderId").asLong(), s.path("customer").path("name").asText(), s.path("customer").path("city").asText()));
        }
        return new Found(result[0].path("hits").path("total").path("value").asLong(), top, millis);
    }

    private static String row(long id, String customer, String city) {
        return "#" + id + " · " + customer + ", " + city;
    }

    /** letters and digits only, so a word can't inject LIKE wildcards */
    public static String[] words(String q) {
        return Arrays.stream(q.toLowerCase().split("\\s+")).map(w -> w.replaceAll("[^a-z0-9]", "")).filter(w -> !w.isEmpty()).toArray(String[]::new);
    }
}
