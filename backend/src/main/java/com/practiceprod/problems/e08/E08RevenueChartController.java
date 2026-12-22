package com.practiceprod.problems.e08;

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

import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * E08 · The revenue-per-day chart for a year (1M orders) is slow. 20 dashboard views, 4 at a time.
 * Broken: GROUP BY day over the orders table on every view.
 * Fixed: date_histogram + sum on the lab-orders index (columnar doc values; the shard request cache serves repeats).
 */
@RestController
@RequestMapping("/api/problems/e08")
public class E08RevenueChartController {

    static final int VIEWS = 20;
    static final int CONCURRENCY = 4;

    /** one chart: days with orders, revenue and orders over the year */
    record Chart(int days, double revenue, long orders) {}

    private final JdbcTemplate jdbc;
    private final Es es;
    private final OrdersSetup setup;
    private final String zone = ZoneId.systemDefault().getId();   // TZ from .env (Asia/Kolkata)

    public E08RevenueChartController(JdbcTemplate jdbc, Es es, OrdersSetup setup) {
        this.jdbc = jdbc;
        this.es = es;
        this.setup = setup;
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        if (m == Mode.FIXED) setup.requireIndex(OrdersSetup.ORDERS);
        Chart[] chart = new Chart[1];
        List<LabRun.Metric> metrics = new ArrayList<>();
        double first = Load.time(() -> chart[0] = m == Mode.BROKEN ? sql() : elasticsearch(false));
        Load.Result r = Load.run(VIEWS, CONCURRENCY, i -> {
            if (m == Mode.BROKEN) sql(); else elasticsearch(true);
        });
        Chart c = chart[0];
        metrics.add(metric("First view (nothing cached)", Load.ms(first)));
        metrics.addAll(r.latencyMetrics());
        metrics.add(metric("Points on the chart", c.days() + " days"));
        metrics.add(metric("Revenue in the chart", "₹" + Load.num(Math.round(c.revenue())) + " · " + Load.num(c.orders()) + " orders"));
        boolean same = true;
        if (m == Mode.FIXED) {   // the same numbers as the database?
            Chart truth = sql();
            same = truth.days() == c.days() && truth.orders() == c.orders() && Math.abs(truth.revenue() - c.revenue()) < 1;
            metrics.add(metric("Same as the SQL chart", same ? "yes" : "no (SQL: " + truth.days() + " days, ₹" + Load.num(Math.round(truth.revenue())) + ")"));
        }
        String summary = m == Mode.BROKEN
                ? "Every view groups 1M rows again: p95 " + Load.ms(r.p95()) + ", and it gets worse as more people open the dashboard."
                : "date_histogram reads column data, and repeat views come from the request cache: p95 " + Load.ms(r.p95()) + ".";
        return new LabRun("E08", m.id(), m == Mode.FIXED && same && r.errors() == 0, summary, metrics);
    }

    private Chart sql() {
        int[] days = {0};
        double[] revenue = {0};
        long[] orders = {0};
        jdbc.query("""
                select date_trunc('day', created_at) as day, sum(total) as revenue, count(*) as orders
                from orders group by 1 order by 1
                """, rs -> {
            days[0]++;
            BigDecimal value = rs.getBigDecimal("revenue");
            revenue[0] += value.doubleValue();
            orders[0] += rs.getLong("orders");
        });   // days in the session time zone: the JVM's (TZ from .env), as the JDBC driver sets it
        return new Chart(days[0], revenue[0], orders[0]);
    }

    private Chart elasticsearch(boolean cache) {
        String body = """
                {"size": 0, "aggs": {"per_day": {
                   "date_histogram": {"field": "createdAt", "calendar_interval": "day", "time_zone": "%s", "min_doc_count": 1},
                   "aggs": {"revenue": {"sum": {"field": "total"}}}}}}
                """.formatted(zone);
        JsonNode result = es.call("POST", "/" + OrdersSetup.ORDERS + "/_search?request_cache=" + cache, body);
        int days = 0;
        double revenue = 0;
        long orders = 0;
        for (JsonNode bucket : result.path("aggregations").path("per_day").path("buckets")) {
            days++;
            revenue += bucket.path("revenue").path("value").asDouble();
            orders += bucket.path("doc_count").asLong();
        }
        return new Chart(days, revenue, orders);
    }
}
