package com.practiceprod.problems.e10;

import com.practiceprod.problems.lab.search.Es;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * E10's copy of the product prices in Elasticsearch (index lab-e10), with injected failures:
 * every 10th write attempt fails like a timeout would. Used by both sides, so they face the same failures.
 */
@Component
public class E10Search {

    static final String INDEX = "lab-e10";
    static final int FAIL_EVERY = 10;

    private final Es es;
    private final AtomicInteger attempts = new AtomicInteger();
    private final AtomicInteger failures = new AtomicInteger();

    public E10Search(Es es) {
        this.es = es;
    }

    void resetFaults() {
        attempts.set(0);
        failures.set(0);
    }

    int failures() { return failures.get(); }

    /**
     * @param version null: plain overwrite (broken); else external version = outbox id, so an older event can
     *                never overwrite a newer one
     * @return false when Elasticsearch already has a newer version (the event is stale, nothing to do)
     */
    boolean write(long productId, BigDecimal price, Long version) {
        if (attempts.incrementAndGet() % FAIL_EVERY == 0) {
            failures.incrementAndGet();
            throw new IllegalStateException("simulated Elasticsearch timeout (write " + attempts.get() + ")");
        }
        String path = "/" + INDEX + "/_doc/" + productId + (version == null ? "" : "?version=" + version + "&version_type=external");
        try {
            es.call("PUT", path, "{\"id\":" + productId + ",\"price\":" + price.toPlainString() + "}");
            return true;
        } catch (ResponseStatusException e) {
            if (e.getStatusCode() == HttpStatus.BAD_GATEWAY && String.valueOf(e.getReason()).contains("said 409")) return false;
            throw e;
        }
    }
}
