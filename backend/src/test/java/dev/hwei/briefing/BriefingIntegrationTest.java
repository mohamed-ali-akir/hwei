package dev.hwei.briefing;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hwei.support.IntegrationTest;
import dev.hwei.support.TestApi;
import dev.hwei.task.TaskService;
import dev.hwei.task.TaskService.TaskDraft;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

@IntegrationTest
class BriefingIntegrationTest {

    @Autowired
    TaskService tasks;

    @Autowired
    Clock clock;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    Environment environment;

    @BeforeEach
    void clean() {
        jdbc.update("delete from task");
        jdbc.update("delete from google_account");
    }

    @Test
    void sansGoogleLeBriefContientQuandMemeLesTaches() {
        tasks.create(new TaskDraft("En retard", null, clock.instant().minus(1, ChronoUnit.DAYS), null));
        tasks.create(new TaskDraft("Dans un mois", null, clock.instant().plus(30, ChronoUnit.DAYS), null));

        var briefing = new TestApi(environment).json(new TestApi(environment).get("/api/v1/briefing"));

        assertThat(briefing.get("tasks").get("items").findValuesAsString("title")).containsExactly("En retard");
        assertThat(briefing.get("events").get("unavailable").asString()).contains("Google n'est pas connecté");
        assertThat(briefing.get("unreadMails").get("unavailable").asString()).contains("Google n'est pas connecté");
        assertThat(briefing.get("summary").isNull()).isTrue();
    }
}
