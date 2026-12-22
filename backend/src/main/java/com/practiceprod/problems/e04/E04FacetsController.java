package com.practiceprod.problems.e04;

import com.fasterxml.jackson.databind.JsonNode;
import com.practiceprod.common.error.BadRequestException;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import com.practiceprod.problems.lab.search.Es;
import com.practiceprod.problems.lab.search.SearchRun;
import com.practiceprod.problems.lab.search.SearchRun.Bucket;
import com.practiceprod.problems.lab.search.SearchRun.Hit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * E04 · Filters with counts make the search page slow.
 * Broken: the hits plus one GROUP BY per filter group: 4 SQL queries per page, each scanning the matches.
 * Fixed: one Elasticsearch request with terms and range aggregations next to the hits.
 */
@RestController
@RequestMapping("/api/problems/e04")
public class E04FacetsController {

    static final String PRICE_BUCKET = """
            case when price < 1000 then 'Under ₹1,000' when price < 5000 then '₹1,000–5,000'
                 when price < 20000 then '₹5,000–20,000' else '₹20,000 and up' end""";
    static final List<String> PRICE_ORDER = List.of("Under ₹1,000", "₹1,000–5,000", "₹5,000–20,000", "₹20,000 and up");

    private final JdbcTemplate jdbc;
    private final Es es;

    public E04FacetsController(JdbcTemplate jdbc, Es es) {
        this.jdbc = jdbc;
        this.es = es;
    }

    @GetMapping("/search")
    public SearchRun search(@RequestParam(defaultValue = "") String q, @RequestParam String mode) {
        String query = q.trim();
        if (query.length() > 100) throw new BadRequestException("q must be at most 100 characters");
        Mode m = Mode.parse(mode);
        return m == Mode.BROKEN ? sql(query) : elasticsearch(query);
    }

    private SearchRun sql(String query) {
        String where = query.isEmpty() ? "" : " where name ilike ? or description ilike ?";
        Object[] args = query.isEmpty() ? new Object[0] : new Object[]{SearchRun.contains(query), SearchRun.contains(query)};
        Object[] r = new Object[5];
        double millis = Load.median(3, () -> {
            r[0] = jdbc.query("select id, name, brand, category, price, sales_count from lab_catalog_product" + where + " order by id limit 10", SearchRun.HIT_ROW, args);
            r[1] = jdbc.queryForObject("select count(*) from lab_catalog_product" + where, Long.class, args);
            r[2] = buckets("select category, count(*) from lab_catalog_product" + where + " group by category order by 2 desc limit 10", args);
            r[3] = buckets("select brand, count(*) from lab_catalog_product" + where + " group by brand order by 2 desc limit 10", args);
            r[4] = buckets("select " + PRICE_BUCKET + " as b, count(*) from lab_catalog_product" + where + " group by b", args);
        });
        @SuppressWarnings("unchecked") List<Bucket> price = new ArrayList<>((List<Bucket>) r[4]);
        price.sort((a, b) -> PRICE_ORDER.indexOf(a.key()) - PRICE_ORDER.indexOf(b.key()));
        Map<String, List<Bucket>> facets = new LinkedHashMap<>();
        facets.put("Category", cast(r[2]));
        facets.put("Brand", cast(r[3]));
        facets.put("Price", price);
        @SuppressWarnings("unchecked") List<Hit> hits = (List<Hit>) r[0];
        return new SearchRun("E04", "broken", "Postgres: hits + count + 3 GROUP BYs", millis, 5, (Long) r[1], hits, facets);
    }

    private SearchRun elasticsearch(String query) {
        String match = query.isEmpty() ? "{\"match_all\":{}}"
                : "{\"multi_match\":{\"query\":" + es.quote(query) + ",\"fields\":[\"name^3\",\"description\"]}}";
        String body = "{\"size\":10,\"track_total_hits\":true," + SearchRun.SOURCE_FIELDS + ",\"query\":" + match + ",\"aggs\":{"
                      + "\"Category\":{\"terms\":{\"field\":\"category\",\"size\":10}},"
                      + "\"Brand\":{\"terms\":{\"field\":\"brand\",\"size\":10}},"
                      + "\"Price\":{\"range\":{\"field\":\"price\",\"ranges\":["
                      + "{\"key\":\"Under ₹1,000\",\"to\":1000},{\"key\":\"₹1,000–5,000\",\"from\":1000,\"to\":5000},"
                      + "{\"key\":\"₹5,000–20,000\",\"from\":5000,\"to\":20000},{\"key\":\"₹20,000 and up\",\"from\":20000}]}}}}";
        JsonNode[] response = new JsonNode[1];
        double millis = Load.median(3, () -> response[0] = es.search(body));
        Map<String, List<Bucket>> facets = new LinkedHashMap<>();
        response[0].path("aggregations").fields().forEachRemaining(agg -> {
            List<Bucket> buckets = new ArrayList<>();
            for (JsonNode b : agg.getValue().path("buckets")) {
                if (b.path("doc_count").asLong() > 0) buckets.add(new Bucket(b.path("key").asText(), b.path("doc_count").asLong()));
            }
            facets.put(agg.getKey(), buckets);
        });
        return new SearchRun("E04", "fixed", "Elasticsearch: hits + 3 aggregations in one request", millis, 1,
                SearchRun.total(response[0]), SearchRun.hits(response[0]), facets);
    }

    private List<Bucket> buckets(String sql, Object[] args) {
        return jdbc.query(sql, (rs, n) -> new Bucket(rs.getString(1), rs.getLong(2)), args);
    }

    @SuppressWarnings("unchecked")
    private static List<Bucket> cast(Object o) {
        return (List<Bucket>) o;
    }
}
