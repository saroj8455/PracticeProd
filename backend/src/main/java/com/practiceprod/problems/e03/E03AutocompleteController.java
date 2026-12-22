package com.practiceprod.problems.e03;

import com.fasterxml.jackson.databind.JsonNode;
import com.practiceprod.common.error.BadRequestException;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import com.practiceprod.problems.lab.search.Es;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * E03 · Autocomplete costs a database scan per keystroke.
 * Broken: name ILIKE '%prefix%' ordered by sales, on every key press (the UI doesn't debounce either).
 * Fixed: search_as_you_type field (edge n-grams built at index time) + a 250 ms debounce in the UI.
 */
@RestController
@RequestMapping("/api/problems/e03")
public class E03AutocompleteController {

    public record Suggestions(String mode, double millis, List<String> names) {}

    private final JdbcTemplate jdbc;
    private final Es es;

    public E03AutocompleteController(JdbcTemplate jdbc, Es es) {
        this.jdbc = jdbc;
        this.es = es;
    }

    @GetMapping("/suggest")
    public Suggestions suggest(@RequestParam String q, @RequestParam String mode) {
        String prefix = q.strip();
        if (prefix.length() > 60) throw new BadRequestException("q must be at most 60 characters");
        Mode m = Mode.parse(mode);
        if (prefix.isEmpty()) return new Suggestions(m.id(), 0, List.of());
        List<String> names = new ArrayList<>();
        double millis;
        if (m == Mode.BROKEN) {
            millis = Load.time(() -> names.addAll(jdbc.queryForList(
                    "select name from lab_catalog_product where name ilike ? order by sales_count desc limit 8",
                    String.class, "%" + prefix.replace("%", "\\%").replace("_", "\\_") + "%")));
        } else {
            String body = "{\"size\":8,\"_source\":[\"name\"],\"sort\":[\"_score\",{\"salesCount\":\"desc\"}],\"query\":{\"multi_match\":{\"query\":" + es.quote(prefix)
                          + ",\"type\":\"bool_prefix\",\"fields\":[\"name.suggest\",\"name.suggest._2gram\",\"name.suggest._3gram\"]}}}";
            JsonNode[] response = new JsonNode[1];
            millis = Load.time(() -> response[0] = es.search(body));
            for (JsonNode h : response[0].path("hits").path("hits")) names.add(h.path("_source").path("name").asText());
        }
        return new Suggestions(m.id(), millis, names);
    }
}
