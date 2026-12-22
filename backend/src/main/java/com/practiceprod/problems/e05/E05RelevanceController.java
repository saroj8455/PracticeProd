package com.practiceprod.problems.e05;

import com.fasterxml.jackson.databind.JsonNode;
import com.practiceprod.common.error.BadRequestException;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import com.practiceprod.problems.lab.search.Es;
import com.practiceprod.problems.lab.search.SearchRun;
import com.practiceprod.problems.lab.search.SearchRun.Hit;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * E05 · Best sellers are buried below weak matches.
 * Broken: text score only; when many products match equally well the order is arbitrary.
 * Fixed: function_score multiplies the text score by log(1 + sales), so popular products rise.
 */
@RestController
@RequestMapping("/api/problems/e05")
public class E05RelevanceController {

    private final Es es;

    public E05RelevanceController(Es es) {
        this.es = es;
    }

    @GetMapping("/search")
    public SearchRun search(@RequestParam String q, @RequestParam String mode) {
        String query = q.trim();
        if (query.isEmpty() || query.length() > 100) throw new BadRequestException("q must be 1 to 100 characters");
        Mode m = Mode.parse(mode);
        String match = "{\"multi_match\":{\"query\":" + es.quote(query) + ",\"fields\":[\"name^3\",\"description\"]}}";
        String clause = m == Mode.BROKEN ? match
                : "{\"function_score\":{\"query\":" + match
                  + ",\"field_value_factor\":{\"field\":\"salesCount\",\"modifier\":\"log1p\",\"missing\":0},\"boost_mode\":\"multiply\"}}";
        String body = "{\"size\":10,\"track_total_hits\":true," + SearchRun.SOURCE_FIELDS + ",\"query\":" + clause + "}";
        JsonNode[] response = new JsonNode[1];
        double millis = Load.median(3, () -> response[0] = es.search(body));
        List<Hit> hits = SearchRun.hits(response[0]);

        // where is the query's real best seller? (one extra query, outside the timing)
        JsonNode best = es.search("{\"size\":1," + SearchRun.SOURCE_FIELDS + ",\"query\":" + match
                                  + ",\"sort\":[{\"salesCount\":\"desc\"}]}");
        List<Hit> top = SearchRun.hits(best);
        String note = null;
        if (!top.isEmpty()) {
            Hit seller = top.get(0);
            int position = 0;
            for (int i = 0; i < hits.size(); i++) if (hits.get(i).id() == seller.id()) position = i + 1;
            double avg = hits.stream().mapToInt(Hit::salesCount).average().orElse(0);
            note = "Best seller (" + Load.num(seller.salesCount()) + " sold): " + (position > 0 ? "position " + position : "not in the top 10")
                   + " · average sales of the top 10: " + Load.num(Math.round(avg));
        }
        return new SearchRun("E05", m.id(), m == Mode.BROKEN ? "Text relevance only" : "Text relevance × log(1 + sales)",
                millis, 1, SearchRun.total(response[0]), hits, null, note);
    }
}
