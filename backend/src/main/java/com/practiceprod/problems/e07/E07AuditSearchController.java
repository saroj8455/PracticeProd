package com.practiceprod.problems.e07;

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
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * E07 · "What happened to order 42 in the last 30 days?" over 3,00,000 audit events (lab_audit_event / lab-audit).
 * Broken: details ILIKE '%order 42%' + created_at range: a full scan, and it also returns order 420, 4201...
 * Fixed: an audit index with a date field: match_phrase "order 42" (whole words) + a range filter.
 */
@RestController
@RequestMapping("/api/problems/e07")
public class E07AuditSearchController {

    /** the orders support asks about; short ids are the ones ILIKE gets wrong */
    static final long[] ORDER_IDS = {42, 7, 315, 1200, 19, 88, 5, 640, 2026, 73, 4711, 12, 900, 3, 150, 64, 18000, 256, 999, 31};
    static final int REPEATS = 3;            // each order searched 3 times: 60 searches
    static final int CONCURRENCY = 4;

    private final JdbcTemplate jdbc;
    private final Es es;
    private final OrdersSetup setup;

    public E07AuditSearchController(JdbcTemplate jdbc, Es es, OrdersSetup setup) {
        this.jdbc = jdbc;
        this.es = es;
        this.setup = setup;
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        setup.requireIndex(OrdersSetup.AUDIT);   // both sides need the generated audit table
        AtomicLong rows = new AtomicLong();
        AtomicLong wrong = new AtomicLong();
        long[] first = new long[2];
        Load.Result r = Load.run(ORDER_IDS.length * REPEATS, CONCURRENCY, i -> {
            long order = ORDER_IDS[i % ORDER_IDS.length];
            List<String> details = m == Mode.BROKEN ? sql(order) : elasticsearch(order);
            long other = details.stream().filter(d -> !aboutOrder(d, order)).count();
            if (i < ORDER_IDS.length) {          // count each order once
                rows.addAndGet(details.size());
                wrong.addAndGet(other);
            }
            if (i == 0) { first[0] = details.size(); first[1] = other; }
        });
        List<LabRun.Metric> metrics = new ArrayList<>(r.latencyMetrics());
        metrics.add(metric("Order 42, last 30 days", Load.num(first[0]) + " events" + (first[1] > 0 ? " (" + Load.num(first[1]) + " about other orders)" : "")));
        metrics.add(metric("Rows returned (20 orders)", Load.num(rows.get())));
        metrics.add(metric("Rows about another order", Load.num(wrong.get())));
        String summary = m == Mode.BROKEN
                ? "Each search scans all 3,00,000 rows, and '%order 42%' also matches order 420, 4200, 4211…: " + Load.num(wrong.get()) + " wrong rows."
                : "match_phrase finds the whole words \"order 42\" with a date filter on an indexed field: p95 " + Load.ms(r.p95()) + ", no wrong rows.";
        return new LabRun("E07", m.id(), m == Mode.FIXED && wrong.get() == 0 && r.errors() == 0, summary, metrics);
    }

    private List<String> sql(long order) {
        return jdbc.queryForList("""
                select details from lab_audit_event
                where details ilike ? and created_at >= now() - interval '30 days'
                order by created_at desc
                """, String.class, "%order " + order + "%");
    }

    private List<String> elasticsearch(long order) {
        String body = """
                {"size": 500, "_source": ["details"], "sort": [{"createdAt": "desc"}],
                 "query": {"bool": {"must": {"match_phrase": {"details": "order %d"}},
                                    "filter": {"range": {"createdAt": {"gte": "now-30d"}}}}}}
                """.formatted(order);
        JsonNode result = es.call("POST", "/" + OrdersSetup.AUDIT + "/_search", body);
        List<String> details = new ArrayList<>();
        for (JsonNode hit : result.path("hits").path("hits")) details.add(hit.path("_source").path("details").asText());
        return details;
    }

    /** the truth: "order 42" as whole words, not the start of "order 420" */
    public static boolean aboutOrder(String details, long order) {
        return Pattern.compile("(?i)\\border " + order + "\\b").matcher(details).find();
    }
}
