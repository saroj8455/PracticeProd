package com.practiceprod.problems.e12;

import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import com.practiceprod.problems.lab.search.CatalogGenerator;
import com.practiceprod.problems.lab.search.CatalogGenerator.CatalogProduct;
import com.practiceprod.problems.lab.search.Es;
import com.practiceprod.problems.lab.search.SearchSetup;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * E12 · A product saved a moment ago can't be found (near real-time search). Import products, then a user
 * saves one more and searches for it right away (import: 200 products).
 * Broken (the usual "fix"): refresh=true on every write, so everything is visible at once but indexing crawls.
 * Fixed: normal writes (visible within the 1 s refresh), bulk for the import, refresh=wait_for only on the user's save.
 */
@RestController
@RequestMapping("/api/problems/e12")
public class E12RefreshController {

    static final String INDEX = "lab-e12";
    static final int IMPORT = 200;

    private final Es es;
    private final SearchSetup setup;

    public E12RefreshController(Es es, SearchSetup setup) {
        this.es = es;
        this.setup = setup;
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        if (es.exists("/" + INDEX)) es.call("DELETE", "/" + INDEX, null);
        es.call("PUT", "/" + INDEX, setup.indexDefinition(null));
        es.call("PUT", "/" + INDEX + "/_settings", "{\"index\":{\"refresh_interval\":\"1s\"}}");
        List<CatalogProduct> products = new ArrayList<>();
        CatalogGenerator.generate(IMPORT + 2, products::add);
        long refreshesBefore = refreshes();

        double importMs = Load.time(() -> {
            if (m == Mode.BROKEN) {
                for (int i = 0; i < IMPORT; i++) put(products.get(i), "?refresh=true");
            } else {
                StringBuilder bulk = new StringBuilder();
                for (int i = 0; i < IMPORT; i++) {
                    bulk.append("{\"index\":{\"_index\":\"").append(INDEX).append("\",\"_id\":\"").append(products.get(i).id()).append("\"}}\n")
                        .append(setup.document(products.get(i))).append('\n');
                }
                es.bulk(bulk.toString());
            }
        });
        long importRefreshes = refreshes() - refreshesBefore;

        // the user saves one product and searches for it at once
        CatalogProduct saved = products.get(IMPORT);
        double saveMs = Load.time(() -> put(saved, m == Mode.BROKEN ? "?refresh=true" : "?refresh=wait_for"));
        boolean found = foundNow(saved);
        // and what a plain save (no refresh option) would have looked like
        CatalogProduct plain = products.get(IMPORT + 1);
        put(plain, "");
        boolean plainFound = foundNow(plain);
        es.call("DELETE", "/" + INDEX, null);

        List<LabRun.Metric> metrics = List.of(
                metric("Import", IMPORT + " products in " + Load.ms(importMs) + " (" + Load.num(Math.round(IMPORT / (importMs / 1000))) + "/s)"),
                metric("Refreshes during the import", importRefreshes),
                metric("User's save", Load.ms(saveMs) + (m == Mode.BROKEN ? " (refresh=true)" : " (refresh=wait_for)")),
                metric("Saved product found right after", found ? "yes" : "no"),
                metric("A plain save, searched at once", plainFound ? "found" : "not found yet (visible within 1 s)"));
        String summary = m == Mode.BROKEN
                ? "Forcing a refresh on every write makes everything visible at once, but costs " + importRefreshes
                  + " refreshes (new segments) for " + IMPORT + " products: writes crawl under load."
                : "The import runs as one bulk request with no forced refresh; only the user's own save waits for the next refresh.";
        return new LabRun("E12", m.id(), m == Mode.FIXED && found, summary, metrics);
    }

    private void put(CatalogProduct p, String params) {
        es.call("PUT", "/" + INDEX + "/_doc/" + p.id() + params, setup.document(p));
    }

    private boolean foundNow(CatalogProduct p) {
        return es.call("POST", "/" + INDEX + "/_search", "{\"query\":{\"term\":{\"id\":" + p.id() + "}}}")
                .path("hits").path("total").path("value").asLong() > 0;
    }

    private long refreshes() {
        return es.call("GET", "/" + INDEX + "/_stats/refresh", null).path("_all").path("primaries").path("refresh").path("total").asLong();
    }
}
