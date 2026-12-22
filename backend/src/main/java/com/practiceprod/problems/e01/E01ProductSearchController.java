package com.practiceprod.problems.e01;

import com.fasterxml.jackson.databind.JsonNode;
import com.practiceprod.common.error.BadRequestException;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import com.practiceprod.problems.lab.search.Es;
import com.practiceprod.problems.lab.search.SearchRun;
import com.practiceprod.problems.lab.search.SearchRun.Hit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * E01 · Product search is slow and returns results in random order.
 * Broken: ILIKE '%term%' on name and description (full scan, no ranking, whole phrase only).
 * Fixed: Elasticsearch multi_match with BM25, name boosted 3x over the description.
 */
@RestController
@RequestMapping("/api/problems/e01")
public class E01ProductSearchController {

    private final JdbcTemplate jdbc;
    private final Es es;

    public E01ProductSearchController(JdbcTemplate jdbc, Es es) {
        this.jdbc = jdbc;
        this.es = es;
    }

    @GetMapping("/search")
    public SearchRun search(@RequestParam String q, @RequestParam String mode) {
        String query = q.trim();
        if (query.isEmpty() || query.length() > 100) throw new BadRequestException("q must be 1 to 100 characters");
        Mode m = Mode.parse(mode);
        if (m == Mode.BROKEN) {
            String like = SearchRun.contains(query);
            Object[] result = new Object[2];
            double millis = Load.median(3, () -> {
                result[0] = jdbc.query("""
                        select id, name, brand, category, price, sales_count from lab_catalog_product
                        where name ilike ? or description ilike ? order by id limit 10
                        """, SearchRun.HIT_ROW, like, like);
                result[1] = jdbc.queryForObject("select count(*) from lab_catalog_product where name ilike ? or description ilike ?",
                        Long.class, like, like);
            });
            @SuppressWarnings("unchecked") List<Hit> hits = (List<Hit>) result[0];
            return new SearchRun("E01", m.id(), "Postgres ILIKE '%…%' (ordered by id)", millis, 2, (Long) result[1], hits, null);
        }
        String body = "{\"size\":10,\"track_total_hits\":true," + SearchRun.SOURCE_FIELDS
                + ",\"query\":{\"multi_match\":{\"query\":" + es.quote(query) + ",\"fields\":[\"name^3\",\"description\"]}}}";
        JsonNode[] response = new JsonNode[1];
        double millis = Load.median(3, () -> response[0] = es.search(body));
        return new SearchRun("E01", m.id(), "Elasticsearch multi_match (ranked by relevance)", millis, 1,
                SearchRun.total(response[0]), SearchRun.hits(response[0]), null);
    }
}
