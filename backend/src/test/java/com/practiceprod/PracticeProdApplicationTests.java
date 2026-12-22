package com.practiceprod;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Boots the whole context against a real Postgres: Flyway runs V1 and Hibernate validates
 * every entity against the schema (ddl-auto=validate).
 */
class PracticeProdApplicationTests extends IntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void flywayCreatesBaseSchema() {
        Integer tables = jdbc.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema = 'public' and table_name in
                ('customer','category','product','users','orders','order_item','payment','audit_log','outbox_event')
                """, Integer.class);
        assertThat(tables).isEqualTo(9);
    }

    /** only Postgres runs in tests: Redis and Kafka are reported down (within the 5 s cap), the endpoint still answers */
    @Test
    void systemServicesListsPostgresRedisAndKafka() throws Exception {
        mvc.perform(get("/api/system/services"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].name").value("PostgreSQL"))
                .andExpect(jsonPath("$[0].up").value(true))
                .andExpect(jsonPath("$[1].name").value("Redis"))
                .andExpect(jsonPath("$[2].name").value("Kafka"));
    }

    @Test
    void pingReturnsUpInIst() throws Exception {
        mvc.perform(get("/api/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.timezone").value("Asia/Kolkata"));
    }

    @Test
    void unknownRouteReturnsProblemDetailNotStackTrace() throws Exception {
        mvc.perform(get("/api/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test
    void jvmDefaultTimeZoneIsIst() {
        assertThat(TimeZone.getDefault().getID()).isEqualTo("Asia/Kolkata");
    }
}
