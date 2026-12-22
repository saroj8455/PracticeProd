package com.practiceprod.problems.e13;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.practiceprod.problems.lab.LabRun;
import com.practiceprod.problems.lab.Load;
import com.practiceprod.problems.lab.Mode;
import com.practiceprod.problems.lab.search.Es;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static com.practiceprod.problems.lab.LabRun.metric;

/**
 * E13 · The cluster slows down or turns yellow. 2,000 products whose sellers send their own attribute keys
 * ("spec_1734": "…", 5 per product out of 3,000 keys), plus one document with a typo ("nmae").
 * Broken: dynamic mapping (a new field per key, until the 1,000-field limit rejects documents), 10 shards and
 * 1 replica on a single node (the replicas can't be placed: yellow).
 * Fixed: dynamic: strict, the attributes as one flattened field, 1 shard and no replica on one node: green.
 */
@RestController
@RequestMapping("/api/problems/e13")
public class E13MappingController {

    static final String INDEX = "lab-e13";
    static final int DOCS = 2000;
    static final int KEYS = 3000;
    static final int KEYS_PER_DOC = 5;
    static final int BATCH = 500;

    private final Es es;
    private final ObjectMapper json;

    public E13MappingController(Es es, ObjectMapper json) {
        this.es = es;
        this.json = json;
    }

    @PostMapping("/run")
    public synchronized LabRun run(@RequestParam String mode) {
        Mode m = Mode.parse(mode);
        if (es.exists("/" + INDEX)) es.call("DELETE", "/" + INDEX, null);
        es.call("PUT", "/" + INDEX, m == Mode.BROKEN
                ? "{\"settings\":{\"number_of_shards\":10,\"number_of_replicas\":1}}"
                : """
                  {"settings": {"number_of_shards": 1, "number_of_replicas": 0},
                   "mappings": {"dynamic": "strict", "properties": {
                     "name": {"type": "text"}, "price": {"type": "scaled_float", "scaling_factor": 100},
                     "attributes": {"type": "flattened"}}}}
                  """);
        int[] rejected = {0, 0};          // [field limit, unknown field]
        String[] firstError = {null};
        double millis = Load.time(() -> {
            List<ObjectNode> docs = documents();
            for (int from = 0; from < docs.size(); from += BATCH) {
                StringBuilder ndjson = new StringBuilder();
                for (ObjectNode doc : docs.subList(from, Math.min(from + BATCH, docs.size()))) {
                    ndjson.append("{\"index\":{\"_index\":\"").append(INDEX).append("\"}}\n").append(doc).append('\n');
                }
                for (JsonNode item : es.bulk(ndjson.toString()).path("items")) {
                    JsonNode error = item.path("index").path("error");
                    if (error.isMissingNode()) continue;
                    String reason = error.path("reason").asText();
                    rejected[reason.contains("strict") ? 1 : 0]++;
                    if (firstError[0] == null) firstError[0] = reason;
                }
            }
        });
        es.call("POST", "/" + INDEX + "/_refresh", null);
        long indexed = es.call("GET", "/" + INDEX + "/_count", null).path("count").asLong();
        JsonNode mapping = es.call("GET", "/" + INDEX + "/_mapping", null).path(INDEX).path("mappings");
        int fields = countFields(mapping.path("properties"));
        JsonNode health = es.call("GET", "/_cluster/health/" + INDEX + "?wait_for_status=yellow&timeout=5s", null);
        String status = health.path("status").asText();
        int unassigned = health.path("unassigned_shards").asInt();
        es.call("DELETE", "/" + INDEX, null);   // a yellow index left behind would turn the whole cluster yellow

        List<LabRun.Metric> metrics = new ArrayList<>();
        metrics.add(metric("Documents sent", Load.num(DOCS + 1)));
        metrics.add(metric("Indexed", Load.num(indexed)));
        metrics.add(metric("Rejected: mapping full", Load.num(rejected[0])));
        metrics.add(metric("Fields in the mapping", Load.num(fields) + " (limit 1,000)"));
        metrics.add(metric("Mapping size", Load.num(Math.round(mapping.toString().length() / 1024.0)) + " KB, in every node's cluster state"));
        metrics.add(metric("Typo field \"nmae\"", rejected[1] > 0 ? "rejected (strict mapping)" : "added as a new field"));
        metrics.add(metric("Shards", m == Mode.BROKEN ? "10 primaries + 10 replicas (" + unassigned + " unassigned)" : "1 primary, no replica (single node)"));
        metrics.add(metric("Index health", status));
        metrics.add(metric("Time", Load.ms(millis)));
        String summary = m == Mode.BROKEN
                ? "Every new key became a field: the mapping hit the 1,000-field limit and " + Load.num(rejected[0])
                  + " products were rejected. Replicas can't go on the only node, so the index is " + status + "."
                : "One flattened field holds any attribute key; the typo was caught instead of becoming a field. One shard, health " + status + ".";
        boolean ok = m == Mode.FIXED && rejected[0] == 0 && indexed == DOCS && "green".equals(status);
        return new LabRun("E13", m.id(), ok, summary, metrics);
    }

    /** seller data: fixed seed, so every run sends the same documents */
    private List<ObjectNode> documents() {
        Random random = new Random(13);
        List<ObjectNode> docs = new ArrayList<>(DOCS + 1);
        docs.add(json.createObjectNode().put("nmae", "Product with a typo").put("price", 499.0));   // first: before the limit is hit
        for (int i = 1; i <= DOCS; i++) {
            ObjectNode doc = json.createObjectNode();
            doc.put("name", "Product " + i).put("price", 100 + random.nextInt(9900) + 0.99);
            ObjectNode attributes = doc.putObject("attributes");
            for (int k = 0; k < KEYS_PER_DOC; k++) attributes.put("spec_" + random.nextInt(KEYS), "value " + random.nextInt(50));
            docs.add(doc);
        }
        return docs;
    }

    /** every mapper counts towards the limit: objects, fields and their sub-fields (text + keyword) */
    public static int countFields(JsonNode properties) {
        int count = 0;
        for (Map.Entry<String, JsonNode> entry : properties.properties()) {
            JsonNode field = entry.getValue();
            count++;
            count += field.path("fields").size();
            if (field.has("properties")) count += countFields(field.path("properties"));
        }
        return count;
    }
}
