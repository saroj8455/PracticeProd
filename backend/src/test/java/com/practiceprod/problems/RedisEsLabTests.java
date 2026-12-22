package com.practiceprod.problems;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.practiceprod.IntegrationTest;
import com.practiceprod.problems.e06.E06OrderSearchController;
import com.practiceprod.problems.e07.E07AuditSearchController;
import com.practiceprod.problems.e13.E13MappingController;
import com.practiceprod.problems.lab.search.CatalogGenerator;
import com.practiceprod.problems.lab.search.CatalogGenerator.CatalogProduct;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Redis & ES lab: the fixed versions really fix it, the broken ones really break, and a missing Elasticsearch is a clear 503. */
class RedisEsLabTests extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Test
    void r02RateLimitPerPodLetsThreeTimesTheLimitThroughButRedisCounterDoesNot() throws Exception {
        mvc.perform(post("/api/problems/r02/run").param("mode", "broken")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.metrics[2].value").value("300 of 450"));
        mvc.perform(post("/api/problems/r02/run").param("mode", "fixed")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.metrics[2].value").value("100 of 450"))
                .andExpect(jsonPath("$.metrics[4].value").value("50 of 50"));
    }

    @Test
    void r05IdempotencyKeyInRedisCreatesEachOrderOnce() throws Exception {
        mvc.perform(post("/api/problems/r05/run").param("mode", "fixed")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.metrics[1].value").value("50"))
                .andExpect(jsonPath("$.metrics[2].value").value("0"));
    }

    @Test
    void r08AtomicStockInRedisNeverOversells() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/problems/r08/run").param("mode", "fixed")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.ok").value(true))
                    .andExpect(jsonPath("$.metrics[2].value").value("10"))
                    .andExpect(jsonPath("$.metrics[3].value").value("0"));
        }
    }

    @Test
    void r08ReadThenWriteOversells() throws Exception {
        mvc.perform(post("/api/problems/r08/run").param("mode", "broken")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(false));
    }

    @Test
    void r03SessionsInRedisSurviveARestartAndAnotherPod() throws Exception {
        mvc.perform(post("/api/problems/r03/run").param("mode", "broken")).andExpect(jsonPath("$.ok").value(false));
        mvc.perform(post("/api/problems/r03/run").param("mode", "fixed")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.metrics[3].value").value("0 of 200"));
    }

    @Test
    void r04LockRunsTheJobOncePerScheduleEvenAfterTheOwnerCrashed() throws Exception {
        mvc.perform(post("/api/problems/r04/run").param("mode", "broken"))
                .andExpect(jsonPath("$.metrics[2].value").value("2, 2, 2, 2, 2"));
        mvc.perform(post("/api/problems/r04/run").param("mode", "fixed")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.metrics[2].value").value("1, 1, 1, 1, 1"));
    }

    @Test
    void r09OtpInRedisBlocksGuessingAndExpires() throws Exception {
        mvc.perform(post("/api/problems/r09/run").param("mode", "fixed")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.metrics[1].value").value("250 of 1000"))
                .andExpect(jsonPath("$.metrics[3].value").value("0 of 50"));
    }

    @Test
    void r11PubSubEvictsOnEveryPod() throws Exception {
        mvc.perform(post("/api/problems/r11/run").param("mode", "broken")).andExpect(jsonPath("$.metrics[3].value").value("100"));
        mvc.perform(post("/api/problems/r11/run").param("mode", "fixed")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.metrics[3].value").value("0"));
    }

    @Test
    void r12EachEventHasItsEffectOnce() throws Exception {
        mvc.perform(post("/api/problems/r12/run").param("mode", "broken")).andExpect(jsonPath("$.metrics[2].value").value("300"));
        mvc.perform(post("/api/problems/r12/run").param("mode", "fixed")).andExpect(status().isOk())
                .andExpect(jsonPath("$.metrics[2].value").value("100"));
    }

    @Test
    void r06CountsEveryViewWithOneRowUpdate() throws Exception {
        mvc.perform(post("/api/problems/r06/run").param("mode", "fixed")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));
    }

    @Test
    void unknownModeIs400() throws Exception {
        mvc.perform(post("/api/problems/r01/run").param("mode", "maybe"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("mode must be 'broken' or 'fixed'"));
    }

    @Test
    void statusShowsElasticsearchDownAndSearchSays503WithHowToStartIt() throws Exception {
        mvc.perform(get("/api/problems/lab/status")).andExpect(status().isOk())
                .andExpect(jsonPath("$.redis.up").value(true))
                .andExpect(jsonPath("$.elasticsearch.up").value(false));
        mvc.perform(get("/api/problems/e01/search").param("q", "headphones").param("mode", "fixed"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail", containsString("docker compose --profile search up -d elasticsearch")));
        mvc.perform(post("/api/problems/lab/search/setup")).andExpect(status().isServiceUnavailable());
    }

    @Test
    void catalogueIsTheSameEveryTimeAndNeverUsesTheSynonymWords() {
        List<CatalogProduct> a = new ArrayList<>();
        List<CatalogProduct> b = new ArrayList<>();
        CatalogGenerator.generate(2000, a::add);
        CatalogGenerator.generate(2000, b::add);
        assertThat(a).isEqualTo(b);
        assertThat(a).allSatisfy(p -> assertThat((p.name() + " " + p.description()).toLowerCase())
                .doesNotContainPattern("\\b(mobile|couch|tshirt|tee|headset|earphones|notebook|trainers|television|cellphone)\\b"));
    }

    @Test
    void systemServicesShowPostgresAndRedisUpAndElasticsearchAsOptional() throws Exception {
        mvc.perform(get("/api/system/services")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("PostgreSQL")).andExpect(jsonPath("$[0].up").value(true))
                .andExpect(jsonPath("$[1].name").value("Redis")).andExpect(jsonPath("$[1].up").value(true))
                .andExpect(jsonPath("$[2].name").value("Kafka"))
                .andExpect(jsonPath("$[3].name").value("Elasticsearch")).andExpect(jsonPath("$[3].up").value(false))
                .andExpect(jsonPath("$[3].optional").value(true))
                .andExpect(jsonPath("$[3].detail", containsString("--profile search")));
    }

    @Test
    void batch3NeedsElasticsearchAndSaysSo() throws Exception {
        mvc.perform(get("/api/problems/lab/status")).andExpect(status().isOk())
                .andExpect(jsonPath("$.orders.orders").value(0))
                .andExpect(jsonPath("$.orders.setup.state").value("idle"));
        mvc.perform(post("/api/problems/lab/orders/setup")).andExpect(status().isServiceUnavailable());
        for (String run : List.of("e06:fixed", "e07:broken", "e08:fixed", "e10:broken", "e13:fixed")) {
            String[] p = run.split(":");
            mvc.perform(post("/api/problems/" + p[0] + "/run").param("mode", p[1]))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.detail", containsString("--profile search")));
        }
    }

    @Test
    void e06AndE08BrokenSidesRunOnPlainSql() throws Exception {
        mvc.perform(post("/api/problems/e06/run").param("mode", "broken")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.metrics[0].label").value("“diya chennai kettle”"));
        mvc.perform(post("/api/problems/e08/run").param("mode", "broken")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(false));
    }

    @Test
    void e07TruthIsWholeWordsAndE06WordsCantInjectWildcards() {
        assertThat(E07AuditSearchController.aboutOrder("Payment for order 42 captured: Rs 120.00", 42)).isTrue();
        assertThat(E07AuditSearchController.aboutOrder("Order 42 status changed from PAID to SHIPPED", 42)).isTrue();
        assertThat(E07AuditSearchController.aboutOrder("Refund requested for order 4211 (reason: damaged item)", 42)).isFalse();
        assertThat(E07AuditSearchController.aboutOrder("Invoice sent for order 420", 42)).isFalse();
        assertThat(E06OrderSearchController.words("  Diya %_ CHENNAI  ket'tle ")).containsExactly("diya", "chennai", "kettle");
    }

    @Test
    void e13CountsEveryMapperTowardsTheFieldLimit() throws Exception {
        var properties = new ObjectMapper().readTree("""
                {"name": {"type": "text", "fields": {"keyword": {"type": "keyword"}}},
                 "attributes": {"properties": {"spec_1": {"type": "text", "fields": {"keyword": {"type": "keyword"}}}}},
                 "price": {"type": "float"}}
                """);
        assertThat(E13MappingController.countFields(properties)).isEqualTo(6);
    }
}
