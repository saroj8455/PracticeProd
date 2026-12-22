package com.practiceprod.problems.e02;

import com.fasterxml.jackson.databind.JsonNode;
import com.practiceprod.common.error.BadRequestException;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import com.practiceprod.problems.lab.search.Es;
import com.practiceprod.problems.lab.search.SearchRun;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * E02 · Typos and other words for the same thing find nothing.
 * Broken: exact token matching (the E01 query): "headphnes" or "couch" find 0 products.
 * Fixed: same index, two more clauses: the synonym analyzer (query time) and fuzziness AUTO.
 */
@RestController
@RequestMapping("/api/problems/e02")
public class E02TyposSynonymsController {

    private final Es es;

    public E02TyposSynonymsController(Es es) {
        this.es = es;
    }

    @GetMapping("/search")
    public SearchRun search(@RequestParam String q, @RequestParam String mode) {
        String query = q.trim();
        if (query.isEmpty() || query.length() > 100) throw new BadRequestException("q must be 1 to 100 characters");
        Mode m = Mode.parse(mode);
        String text = es.quote(query);
        String fields = "\"fields\":[\"name^3\",\"description\"]";
        String clause = m == Mode.BROKEN
                ? "{\"multi_match\":{\"query\":" + text + "," + fields + "}}"
                : "{\"bool\":{\"should\":["
                  + "{\"multi_match\":{\"query\":" + text + "," + fields + ",\"analyzer\":\"lab_synonyms\",\"boost\":2}},"
                  + "{\"multi_match\":{\"query\":" + text + "," + fields + ",\"fuzziness\":\"AUTO\",\"prefix_length\":1}}]}}";
        String body = "{\"size\":10,\"track_total_hits\":true," + SearchRun.SOURCE_FIELDS + ",\"query\":" + clause + "}";
        JsonNode[] response = new JsonNode[1];
        double millis = Load.median(3, () -> response[0] = es.search(body));
        return new SearchRun("E02", m.id(), m == Mode.BROKEN ? "Elasticsearch, exact words only" : "Elasticsearch + synonyms + fuzziness",
                millis, 1, SearchRun.total(response[0]), SearchRun.hits(response[0]), null);
    }
}
