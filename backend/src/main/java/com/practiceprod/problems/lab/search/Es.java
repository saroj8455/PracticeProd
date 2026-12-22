package com.practiceprod.problems.lab.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.elasticsearch.client.Request;
import org.elasticsearch.client.Response;
import org.elasticsearch.client.ResponseException;
import org.elasticsearch.client.RestClient;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;

/**
 * Thin wrapper over the Elasticsearch low-level REST client: raw JSON in, Jackson tree out,
 * so the queries read exactly like the guide's snippets. Elasticsearch is optional (compose profile
 * "search"): when it's down, calls fail with 503 and a hint how to start it.
 */
@Component
public class Es {

    public static final String ALIAS = "lab-products";
    public static final String INDEX = "lab-products-v1";
    static final String START_HINT = "Elasticsearch isn't running. Start it with: docker compose --profile search up -d elasticsearch";

    private final RestClient client;
    private final ObjectMapper json;

    public Es(RestClient client, ObjectMapper json) {
        this.client = client;
        this.json = json;
    }

    public JsonNode call(String method, String path, String body) {
        Request request = new Request(method, path);
        if (body != null) request.setJsonEntity(body);
        try {
            Response response = client.performRequest(request);
            if (response.getEntity() == null) return json.createObjectNode();
            try (InputStream in = response.getEntity().getContent()) {
                return json.readTree(in);
            }
        } catch (ResponseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Elasticsearch said " + e.getResponse().getStatusLine().getStatusCode() + " for " + method + " " + path);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, START_HINT);
        }
    }

    public JsonNode search(String body) {
        return call("POST", "/" + ALIAS + "/_search", body);
    }

    /** NDJSON body for _bulk */
    public JsonNode bulk(String ndjson) {
        Request request = new Request("POST", "/_bulk");
        request.setEntity(new org.apache.http.entity.StringEntity(ndjson, org.apache.http.entity.ContentType.create("application/x-ndjson", "UTF-8")));
        try {
            Response response = client.performRequest(request);
            try (InputStream in = response.getEntity().getContent()) {
                return json.readTree(in);
            }
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, START_HINT);
        }
    }

    public boolean exists(String path) {
        try {
            return client.performRequest(new Request("HEAD", path)).getStatusLine().getStatusCode() == 200;
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, START_HINT);
        }
    }

    /** null when Elasticsearch can't be reached */
    public String version() {
        try {
            Response response = client.performRequest(new Request("GET", "/"));
            try (InputStream in = response.getEntity().getContent()) {
                return json.readTree(in).path("version").path("number").asText(null);
            }
        } catch (IOException e) {
            return null;
        }
    }

    public String quote(String text) {
        try {
            return json.writeValueAsString(text);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
