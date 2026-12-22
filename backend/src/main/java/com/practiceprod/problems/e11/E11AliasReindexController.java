package com.practiceprod.problems.e11;

import com.fasterxml.jackson.databind.JsonNode;
import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import com.practiceprod.problems.lab.search.Es;
import com.practiceprod.problems.lab.search.SearchSetup;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * E11 · Changing a mapping needs downtime. A small index of its own ("lab-e11", 20,000 products) is rebuilt
 * while a user searches every 20 ms.
 * Broken: the app uses the index name directly: delete it, create it again, reload everything.
 * Fixed: the app uses an alias: build the other version next to it, then switch the alias in one atomic call.
 */
@RestController
@RequestMapping("/api/problems/e11")
public class E11AliasReindexController {

    static final String ALIAS = "lab-e11";
    static final int SIZE = 20_000;

    private final Es es;
    private final SearchSetup setup;

    public E11AliasReindexController(Es es, SearchSetup setup) {
        this.es = es;
        this.setup = setup;
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        String current = currentIndex();
        if (current == null) {   // first run: the version the app starts with
            current = ALIAS + "-v1";
            create(current, true);
        }
        AtomicBoolean done = new AtomicBoolean();
        AtomicInteger searches = new AtomicInteger(), failed = new AtomicInteger(), empty = new AtomicInteger();
        ExecutorService user = Executors.newSingleThreadExecutor();
        Future<?> searching = user.submit(() -> {
            while (!done.get()) {
                searches.incrementAndGet();
                try {
                    JsonNode r = es.call("POST", "/" + ALIAS + "/_search", "{\"size\":5,\"query\":{\"match\":{\"name\":\"headphones\"}}}");
                    if (r.path("hits").path("total").path("value").asLong() == 0) empty.incrementAndGet();
                } catch (RuntimeException e) {
                    failed.incrementAndGet();
                }
                Load.sleep(20);
            }
        });
        String served;
        double millis;
        try {
            Load.sleep(200);   // the user is already searching
            String from = current;
            if (m == Mode.BROKEN) {
                millis = Load.time(() -> {
                    es.call("DELETE", "/" + from, null);
                    create(from, true);
                });
                served = from;
            } else {
                String next = from.endsWith("-v1") ? ALIAS + "-v2" : ALIAS + "-v1";
                millis = Load.time(() -> {
                    if (es.exists("/" + next)) es.call("DELETE", "/" + next, null);
                    create(next, false);
                    es.call("POST", "/_aliases", "{\"actions\":[{\"remove\":{\"index\":\"" + from + "\",\"alias\":\"" + ALIAS + "\"}},"
                                                 + "{\"add\":{\"index\":\"" + next + "\",\"alias\":\"" + ALIAS + "\"}}]}");
                    es.call("DELETE", "/" + from, null);
                });
                served = next;
            }
            Load.sleep(200);
        } finally {
            done.set(true);
            try { searching.get(); } catch (Exception ignored) { /* counted above */ }
            user.shutdownNow();
        }
        int broken = failed.get() + empty.get();
        List<LabRun.Metric> metrics = List.of(
                metric("Index rebuilt", Load.num(SIZE) + " products, new mapping"),
                metric("Rebuild time", Load.ms(millis)),
                metric("Searches by a user meanwhile", searches.get()),
                metric("Failed (index missing)", failed.get()),
                metric("Returned 0 products", empty.get()),
                metric("Alias now points to", served));
        String summary = m == Mode.BROKEN
                ? broken + " of " + searches.get() + " searches failed or found nothing while the index was deleted and rebuilt."
                : "The new version was built next to the old one and the alias switched in one atomic call: no search noticed.";
        return new LabRun("E11", m.id(), broken == 0, summary, metrics);
    }

    private void create(String index, boolean withAlias) {
        es.call("PUT", "/" + index, setup.indexDefinition(withAlias ? ALIAS : null));
        setup.bulkLoad(index, SIZE, done -> { });
    }

    /** the concrete index behind the alias, or null */
    private String currentIndex() {
        if (!es.exists("/_alias/" + ALIAS)) return null;
        var names = es.call("GET", "/_alias/" + ALIAS, null).fieldNames();
        return names.hasNext() ? names.next() : null;
    }
}
