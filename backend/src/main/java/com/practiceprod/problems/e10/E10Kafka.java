package com.practiceprod.problems.e10;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.util.backoff.FixedBackOff;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * E10 fixed side, after the outbox: the topic, and the consumer that copies each price change into Elasticsearch.
 * A failed write throws, and the error handler retries it (100 ms apart); the message is never lost. Messages are
 * keyed by product id, so the changes of one product stay in order; the external version makes a replay harmless.
 * The listener is off in tests (lab.e10.listener=false: no Kafka there).
 */
@Slf4j
@Configuration
public class E10Kafka {

    static final String TOPIC = "lab.e10.product-changed";

    private final E10Search search;
    private final ObjectMapper json;
    private final AtomicInteger handled = new AtomicInteger();
    private final AtomicInteger retries = new AtomicInteger();

    public E10Kafka(E10Search search, ObjectMapper json) {
        this.search = search;
        this.json = json;
    }

    @Bean
    NewTopic labE10Topic() {
        return TopicBuilder.name(TOPIC).partitions(3).replicas(1).build();
    }

    /** retry a failed record 5 times, 100 ms apart (Boot wires this into the listener container factory) */
    @Bean
    CommonErrorHandler labErrorHandler() {
        DefaultErrorHandler handler = new DefaultErrorHandler(new FixedBackOff(100, 5));
        handler.setRetryListeners((record, ex, attempt) -> retries.incrementAndGet());
        return handler;
    }

    @KafkaListener(id = "lab-e10", topics = TOPIC, autoStartup = "${lab.e10.listener:true}",
                   properties = "auto.offset.reset=earliest")
    public void onProductChanged(@Payload String message, @Header(KafkaHeaders.RECEIVED_KEY) String key) throws IOException {
        JsonNode event = json.readTree(message);
        boolean applied = search.write(event.path("productId").asLong(), event.path("price").decimalValue(), event.path("outboxId").asLong());
        if (!applied) log.debug("E10: stale event {} for product {} skipped", event.path("outboxId"), key);
        handled.incrementAndGet();
    }

    void resetCounters() {
        handled.set(0);
        retries.set(0);
    }

    int handled() { return handled.get(); }

    int retries() { return retries.get(); }
}
