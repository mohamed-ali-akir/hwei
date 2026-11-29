package dev.hwei;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hwei.support.IntegrationTest;
import dev.hwei.support.TestApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

@IntegrationTest
class HweiApplicationTests {

    @Autowired
    Environment environment;

    @Autowired
    JdbcTemplate jdbc;

    TestApi api;

    @BeforeEach
    void setUp() {
        api = new TestApi(environment);
    }

    @Test
    void leHealthcheckEstPublic() {
        var response = api.getWithoutToken("/actuator/health");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).contains("UP");
    }

    @Test
    void lApiRefuseLesRequetesSansJeton() {
        assertThat(api.getWithoutToken("/api/v1/conversations").status()).isEqualTo(401);
    }

    @Test
    void laDocumentationDeLApiEstDesactiveeParDefaut() {
        assertThat(api.getWithoutToken("/v3/api-docs").status()).isEqualTo(404);
        assertThat(api.get("/v3/api-docs").status()).isEqualTo(404);
        assertThat(api.getWithoutToken("/swagger-ui.html").status()).isEqualTo(404);
    }

    @Test
    void lesListesOntLeurIndex() {
        assertThat(jdbc.queryForList("select indexname from pg_indexes where schemaname = current_schema()", String.class))
                .contains("idx_task_done", "idx_memory_fact_updated_at", "idx_pending_action_executor_status");
    }

    @Test
    void lApiAccepteLeBonJeton() {
        assertThat(api.get("/api/v1/conversations").status()).isEqualTo(200);
    }
}
