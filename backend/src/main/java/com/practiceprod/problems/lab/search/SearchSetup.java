package com.practiceprod.problems.lab.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.practiceprod.problems.lab.search.CatalogGenerator.CatalogProduct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Array;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * One-time setup for the search problems (runs in the background, the Lab page polls the progress):
 * 1. writes the generated catalogue to Postgres (lab_catalog_product, no text index: the "before" side)
 * 2. creates the Elasticsearch index with its mapping and analyzers behind the alias "lab-products"
 * 3. bulk-indexes the same products (E14: batches of 2,000, refresh off during the load)
 */
@Slf4j
@Service
public class SearchSetup {

    public static final int DEFAULT_SIZE = 100_000;
    static final int BATCH = 2_000;

    /** synonym rules for E02 (query time only, so they can change without a reindex) */
    static final List<String> SYNONYMS = List.of(
            "mobile, phone, smartphone, cellphone", "tshirt, t-shirt, tee", "headphones, headset, earphones",
            "sneakers, trainers", "sofa, couch", "laptop, notebook", "tv, television");

    public record Progress(String state, String phase, long done, long total, String message, Double seconds) {
        static Progress idle() { return new Progress("idle", null, 0, 0, null, null); }
    }

    private final JdbcTemplate jdbc;
    private final Es es;
    private final ObjectMapper json;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "lab-search-setup"));
    private volatile Progress progress = Progress.idle();

    public SearchSetup(JdbcTemplate jdbc, Es es, ObjectMapper json) {
        this.jdbc = jdbc;
        this.es = es;
        this.json = json;
    }

    public Progress progress() { return progress; }

    public synchronized Progress start(int size) {
        if ("running".equals(progress.state())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Setup is already running");
        if (es.version() == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, Es.START_HINT);
        progress = new Progress("running", "Writing products to Postgres", 0, size, null, null);
        worker.submit(() -> run(size));
        return progress;
    }

    private void run(int size) {
        long started = System.nanoTime();
        try {
            writePostgres(size);
            createIndex();
            index(size);
            double seconds = (System.nanoTime() - started) / 1e9;
            progress = new Progress("done", "Ready", size, size, null, Math.round(seconds * 10) / 10.0);
            log.info("Lab search setup: {} products in {} s", size, progress.seconds());
        } catch (RuntimeException e) {
            log.warn("Lab search setup failed", e);
            progress = new Progress("failed", progress.phase(), progress.done(), size, e.getMessage(), null);
        }
    }

    private void writePostgres(int size) {
        jdbc.execute("truncate lab_catalog_product");
        List<CatalogProduct> batch = new ArrayList<>(BATCH);
        CatalogGenerator.generate(size, p -> {
            batch.add(p);
            if (batch.size() == BATCH) {
                insert(batch);
                progress = new Progress("running", "Writing products to Postgres", p.id(), size, null, null);
            }
        });
        insert(batch);
        jdbc.execute("analyze lab_catalog_product");
    }

    /** one INSERT ... SELECT FROM unnest(arrays) per batch: fast without driver-specific COPY */
    private void insert(List<CatalogProduct> batch) {
        if (batch.isEmpty()) return;
        jdbc.update("""
                insert into lab_catalog_product (id, name, brand, category, description, price, sales_count)
                select * from unnest(?::bigint[], ?::text[], ?::text[], ?::text[], ?::text[], ?::numeric[], ?::int[])
                """, ps -> {
            var c = ps.getConnection();
            Array[] arrays = {
                    c.createArrayOf("bigint", batch.stream().map(CatalogProduct::id).toArray()),
                    c.createArrayOf("text", batch.stream().map(CatalogProduct::name).toArray()),
                    c.createArrayOf("text", batch.stream().map(CatalogProduct::brand).toArray()),
                    c.createArrayOf("text", batch.stream().map(CatalogProduct::category).toArray()),
                    c.createArrayOf("text", batch.stream().map(CatalogProduct::description).toArray()),
                    c.createArrayOf("numeric", batch.stream().map(CatalogProduct::price).toArray()),
                    c.createArrayOf("int4", batch.stream().map(CatalogProduct::salesCount).toArray())};
            for (int i = 0; i < arrays.length; i++) ps.setArray(i + 1, arrays[i]);
        });
        batch.clear();
    }

    private void createIndex() {
        progress = new Progress("running", "Creating the Elasticsearch index", 0, progress.total(), null, null);
        if (es.exists("/" + Es.INDEX)) es.call("DELETE", "/" + Es.INDEX, null);
        es.call("PUT", "/" + Es.INDEX, indexDefinition(Es.ALIAS));
    }

    /**
     * E13: strict mapping (no field explosion), 1 shard, no replica on a single node. Refresh is off, for the bulk load:
     * {@link #bulkLoad} switches it back on. Also used by E11/E12/E14 for their own small indices.
     *
     * @param alias alias to create with the index, or null for none
     */
    public String indexDefinition(String alias) {
        ObjectNode body = json.createObjectNode();
        ObjectNode settings = body.putObject("settings");
        settings.put("number_of_shards", 1).put("number_of_replicas", 0).put("refresh_interval", "-1");
        ObjectNode analysis = settings.putObject("analysis");
        ObjectNode synonyms = analysis.putObject("filter").putObject("lab_synonyms");
        synonyms.put("type", "synonym_graph");
        SYNONYMS.forEach(synonyms.putArray("synonyms")::add);
        ObjectNode analyzer = analysis.putObject("analyzer").putObject("lab_synonyms");
        analyzer.put("tokenizer", "standard");
        analyzer.putArray("filter").add("lowercase").add("lab_synonyms");

        ObjectNode mappings = body.putObject("mappings");
        mappings.put("dynamic", "strict");
        ObjectNode props = mappings.putObject("properties");
        props.putObject("id").put("type", "long");
        ObjectNode name = props.putObject("name");
        name.put("type", "text");
        name.putObject("fields").putObject("suggest").put("type", "search_as_you_type");
        props.putObject("brand").put("type", "keyword");
        props.putObject("category").put("type", "keyword");
        props.putObject("description").put("type", "text");
        props.putObject("price").put("type", "scaled_float").put("scaling_factor", 100);
        props.putObject("salesCount").put("type", "integer");
        if (alias != null) body.putObject("aliases").putObject(alias);
        return body.toString();
    }

    private void index(int size) {
        bulkLoad(Es.INDEX, size, done -> progress = new Progress("running", "Indexing into Elasticsearch (bulk)", done, size, null, null));
    }

    /** E14: the generated products into an index, 2,000 per _bulk request, then refresh back on (1 s) */
    public void bulkLoad(String index, int size, java.util.function.LongConsumer onBatch) {
        StringBuilder ndjson = new StringBuilder();
        int[] inBatch = {0};
        CatalogGenerator.generate(size, p -> {
            ndjson.append("{\"index\":{\"_index\":\"").append(index).append("\",\"_id\":\"").append(p.id()).append("\"}}\n");
            ndjson.append(document(p)).append('\n');
            if (++inBatch[0] == BATCH) {
                sendBulk(ndjson);
                inBatch[0] = 0;
                onBatch.accept(p.id());
            }
        });
        if (inBatch[0] > 0) sendBulk(ndjson);
        es.call("PUT", "/" + index + "/_settings", "{\"index\":{\"refresh_interval\":\"1s\"}}");
        es.call("POST", "/" + index + "/_refresh", null);
    }

    /** one product as an Elasticsearch document (JSON) */
    public String document(CatalogProduct p) {
        ObjectNode doc = json.createObjectNode();
        doc.put("id", p.id()).put("name", p.name()).put("brand", p.brand()).put("category", p.category())
           .put("description", p.description()).put("price", p.price()).put("salesCount", p.salesCount());
        return doc.toString();
    }

    private void sendBulk(StringBuilder ndjson) {
        JsonNode result = es.bulk(ndjson.toString());
        ndjson.setLength(0);
        if (result.path("errors").asBoolean()) {
            throw new IllegalStateException("bulk indexing reported errors: " + result.path("items").path(0));
        }
    }
}
