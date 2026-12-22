package com.practiceprod.problems.e14;

import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import com.practiceprod.problems.lab.search.CatalogGenerator;
import com.practiceprod.problems.lab.search.Es;
import com.practiceprod.problems.lab.search.SearchSetup;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * E14 · Bulk indexing takes an hour. 1,000 products into a fresh index.
 * Broken: one HTTP request per document, refresh every second.
 * Fixed: _bulk with 2,000 documents per request, refresh off during the load, back on afterwards.
 */
@RestController
@RequestMapping("/api/problems/e14")
public class E14BulkIndexController {

    static final String INDEX = "lab-e14";
    static final int DOCS = 1000;

    private final Es es;
    private final SearchSetup setup;

    public E14BulkIndexController(Es es, SearchSetup setup) {
        this.es = es;
        this.setup = setup;
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        if (es.exists("/" + INDEX)) es.call("DELETE", "/" + INDEX, null);
        es.call("PUT", "/" + INDEX, setup.indexDefinition(null));
        AtomicInteger requests = new AtomicInteger();
        double millis;
        if (m == Mode.BROKEN) {
            es.call("PUT", "/" + INDEX + "/_settings", "{\"index\":{\"refresh_interval\":\"1s\"}}");
            millis = Load.time(() -> CatalogGenerator.generate(DOCS, p -> {
                es.call("PUT", "/" + INDEX + "/_doc/" + p.id(), setup.document(p));
                requests.incrementAndGet();
            }));
        } else {
            millis = Load.time(() -> setup.bulkLoad(INDEX, DOCS, done -> { }));
            requests.set((DOCS + 1999) / 2000);   // + 2 small settings/refresh calls
        }
        es.call("POST", "/" + INDEX + "/_refresh", null);
        long count = es.call("GET", "/" + INDEX + "/_count", null).path("count").asLong();
        es.call("DELETE", "/" + INDEX, null);
        double perSecond = DOCS / (millis / 1000);
        double fullCatalogSeconds = 100_000 / perSecond;
        List<LabRun.Metric> metrics = List.of(
                metric("Documents", Load.num(DOCS)),
                metric("HTTP requests", Load.num(requests.get())),
                metric("Time", Load.ms(millis)),
                metric("Throughput", Load.num(Math.round(perSecond)) + " docs/s"),
                metric("1,00,000 products would take", Load.ms(fullCatalogSeconds * 1000)),
                metric("Documents in the index", Load.num(count)));
        String summary = m == Mode.BROKEN
                ? "One round trip per document: " + Load.num(Math.round(perSecond)) + " docs/s, so the full catalogue would take " + Load.ms(fullCatalogSeconds * 1000) + "."
                : "One _bulk request (batches of 2,000) with refresh off: " + Load.num(Math.round(perSecond)) + " docs/s.";
        return new LabRun("E14", m.id(), m == Mode.FIXED && count == DOCS, summary, metrics);
    }
}
