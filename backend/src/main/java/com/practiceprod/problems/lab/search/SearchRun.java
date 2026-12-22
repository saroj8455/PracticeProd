package com.practiceprod.problems.lab.search;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * One search, broken or fixed, as the Lab page shows it.
 *
 * @param engine  what answered ("Postgres ILIKE", "Elasticsearch multi_match"...)
 * @param millis  server-side time of the search (median of 3 for E01, E02, E04)
 * @param queries round trips to the database / search engine
 * @param facets  E04 only: filter name -> buckets
 */
public record SearchRun(String problem, String mode, String engine, double millis, int queries, long total,
                        List<Hit> hits, Map<String, List<Bucket>> facets, String note) {

    public SearchRun(String problem, String mode, String engine, double millis, int queries, long total,
                     List<Hit> hits, Map<String, List<Bucket>> facets) {
        this(problem, mode, engine, millis, queries, total, hits, facets, null);
    }

    public record Hit(long id, String name, String brand, String category, BigDecimal price, int salesCount) {}

    public record Bucket(String key, long count) {}

    public static final RowMapper<Hit> HIT_ROW = (rs, n) -> new Hit(rs.getLong("id"), rs.getString("name"),
            rs.getString("brand"), rs.getString("category"), rs.getBigDecimal("price"), rs.getInt("sales_count"));

    public static final String SOURCE_FIELDS = "\"_source\":[\"id\",\"name\",\"brand\",\"category\",\"price\",\"salesCount\"]";

    public static List<Hit> hits(JsonNode response) {
        List<Hit> hits = new ArrayList<>();
        for (JsonNode h : response.path("hits").path("hits")) {
            JsonNode s = h.path("_source");
            hits.add(new Hit(s.path("id").asLong(), s.path("name").asText(), s.path("brand").asText(),
                    s.path("category").asText(), s.path("price").decimalValue(), s.path("salesCount").asInt()));
        }
        return hits;
    }

    public static long total(JsonNode response) {
        return response.path("hits").path("total").path("value").asLong();
    }

    /** '%term%' with LIKE wildcards in the user's text escaped */
    public static String contains(String q) {
        return "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }
}
