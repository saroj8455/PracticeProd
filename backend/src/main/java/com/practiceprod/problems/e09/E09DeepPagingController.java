package com.practiceprod.problems.e09;

import com.fasterxml.jackson.databind.JsonNode;
import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import com.practiceprod.problems.lab.search.Es;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * E09 · Page 500 is slow or fails. All products by price, 50 per page.
 * Broken: from + size. Each page collects and sorts from+size hits, and past 10,000 hits it fails.
 * Fixed: search_after with a point in time (PIT): every page costs the same, any depth works.
 */
@RestController
@RequestMapping("/api/problems/e09")
public class E09DeepPagingController {

    static final int SIZE = 50;
    static final List<Integer> SHOWN = List.of(1, 50, 100, 199, 201);   // page 201 starts at hit 10,000
    static final int LAST = 201;

    private final Es es;

    public E09DeepPagingController(Es es) {
        this.es = es;
    }

    @PostMapping("/run")
    public LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        List<LabRun.Metric> metrics = new ArrayList<>();
        boolean failed = false;
        if (m == Mode.BROKEN) {
            for (int page : SHOWN) {
                int from = (page - 1) * SIZE;
                String body = "{\"from\":" + from + ",\"size\":" + SIZE + ",\"_source\":[\"id\"],\"sort\":[{\"price\":\"desc\"},{\"id\":\"asc\"}]}";
                try {
                    double ms = Load.median(3, () -> es.search(body));
                    metrics.add(metric("Page " + page + " (from " + Load.num(from) + ")", Load.ms(ms)));
                } catch (ResponseStatusException e) {
                    if (e.getStatusCode() != HttpStatus.BAD_GATEWAY) throw e;
                    failed = true;
                    metrics.add(metric("Page " + page + " (from " + Load.num(from) + ")", "fails: result window is too large"));
                }
            }
            return new LabRun("E09", m.id(), false, failed
                    ? "Deep pages get slower (each one sorts from + size hits) and past 10,000 hits Elasticsearch refuses."
                    : "Deep pages get slower: each one collects and sorts from + size hits.", metrics);
        }

        String pit = es.call("POST", "/" + Es.ALIAS + "/_pit?keep_alive=1m", null).path("id").asText();
        try {
            JsonNode after = null;
            long walkStart = System.nanoTime();
            Set<Integer> shown = Set.copyOf(SHOWN);
            for (int page = 1; page <= LAST; page++) {
                String body = "{\"size\":" + SIZE + ",\"_source\":[\"id\"],\"pit\":{\"id\":" + es.quote(pit) + ",\"keep_alive\":\"1m\"},"
                              + "\"sort\":[{\"price\":\"desc\"},{\"_shard_doc\":\"asc\"}]"
                              + (after == null ? "" : ",\"search_after\":" + after) + "}";
                JsonNode[] response = new JsonNode[1];
                double ms = Load.time(() -> response[0] = es.call("POST", "/_search", body));
                JsonNode hits = response[0].path("hits").path("hits");
                if (hits.isEmpty()) break;
                after = hits.get(hits.size() - 1).path("sort");
                if (shown.contains(page)) metrics.add(metric("Page " + page + " (after hit " + Load.num((long) (page - 1) * SIZE) + ")", Load.ms(ms)));
            }
            metrics.add(metric("All " + LAST + " pages, one after another", Load.ms((System.nanoTime() - walkStart) / 1e6)));
        } finally {
            es.call("DELETE", "/_pit", "{\"id\":" + es.quote(pit) + "}");
        }
        return new LabRun("E09", m.id(), true,
                "search_after continues from the last hit of the previous page, so page 201 costs the same as page 1 and there's no 10,000 limit.", metrics);
    }
}
