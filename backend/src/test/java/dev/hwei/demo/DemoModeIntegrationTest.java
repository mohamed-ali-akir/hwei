package dev.hwei.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hwei.google.CalendarClient;
import dev.hwei.google.GmailClient;
import dev.hwei.google.GmailClient.OutgoingMail;
import dev.hwei.google.GoogleConnection;
import dev.hwei.support.DemoDatabaseInitializer;
import dev.hwei.support.TestApi;
import dev.hwei.support.TestApi.SseEvent;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

/**
 * Le mode démo démarre l'application complète sans aucun client Google réel, avec un agenda et une boîte
 * fictifs. Ollama pointe vers un port fermé : les réponses de l'IA sont donc simulées.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "hwei.ai.ollama.base-url=http://127.0.0.1:9")
@ActiveProfiles({"test", "demo"})
@ContextConfiguration(initializers = DemoDatabaseInitializer.class)
class DemoModeIntegrationTest {

    /** Toutes les classes qui parlent à Google : aucune ne doit exister dans le contexte de la démo. */
    static final List<String> REAL_GOOGLE_CLASSES = List.of(
            "dev.hwei.google.GoogleApi",
            "dev.hwei.google.GoogleAuthService",
            "dev.hwei.google.GoogleCalendarClient",
            "dev.hwei.google.GoogleGmailClient",
            "dev.hwei.google.GoogleConfig");

    @Autowired
    ApplicationContext context;

    @Autowired
    Environment environment;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    DemoData data;

    TestApi api;

    @BeforeEach
    void setUp() {
        data.reset();
        api = new TestApi(environment);
    }

    @Test
    void aucunBeanClientGoogleReelNEstCree() throws ClassNotFoundException {
        for (String name : REAL_GOOGLE_CLASSES) {
            Class<?> type = Class.forName(name);
            assertThat(context.getBeanNamesForType(type)).as(name).isEmpty();
        }
        assertThat(context.containsBean("googleRestClient")).isFalse();
        assertThat(context.getBean(CalendarClient.class)).isInstanceOf(DemoCalendar.class);
        assertThat(context.getBean(GmailClient.class)).isInstanceOf(DemoMailbox.class);
        assertThat(context.getBean(GoogleConnection.class)).isInstanceOf(DemoGoogleConnection.class);
    }

    @Test
    void laDemoTourneSurSaPropreBase() {
        assertThat(jdbc.queryForObject("select current_database()", String.class)).isEqualTo(DemoGuard.DATABASE);
    }

    @Test
    void googleApparaitConnecteAUnCompteFictifQuOnNePeutNiChangerNiDeconnecter() {
        var status = api.json(api.get("/api/v1/integrations/google"));
        assertThat(status.get("connected").asBoolean()).isTrue();
        assertThat(status.get("email").asString()).endsWith(".example");

        assertThat(api.post("/api/v1/integrations/google/connect", Map.of()).status()).isEqualTo(409);
        assertThat(api.delete("/api/v1/integrations/google").status()).isEqualTo(409);
        var callback = api.getWithoutToken("/api/v1/integrations/google/callback?code=x&state=y");
        assertThat(callback.status()).isEqualTo(400);
        assertThat(callback.body()).contains("Mode démo");
    }

    @Test
    void leBriefMontreLAgendaLesMailsEtLesTachesFictifs() {
        var briefing = api.json(api.get("/api/v1/briefing"));

        assertThat(briefing.get("events").get("unavailable").isNull()).isTrue();
        assertThat(briefing.get("events").get("items").findValuesAsString("title"))
                .containsExactly("Cours de développement web (SLAM)", "Entretien de stage : Agence Pixel Nord",
                        "Futsal avec l'équipe");
        assertThat(briefing.get("unreadMails").get("items").findValuesAsString("subject"))
                .contains("Confirmation de ton entretien de stage", "Planning des épreuves blanches E5")
                .doesNotContain("Notes du TP Docker");
        assertThat(briefing.get("tasks").get("items").findValuesAsString("title"))
                .contains("Préparer la présentation du projet Hwei", "Signer et rapporter la convention de stage");
    }

    @Test
    void leResumeDuBriefEstSimuleSansOllama() {
        var briefing = api.json(api.get("/api/v1/briefing?summary=true"));

        assertThat(briefing.get("summary").asString()).contains("3 événement(s)").contains(SimulatedAgentRunner.NOTE);
    }

    @Test
    void lesTachesEtLesSouvenirsFictifsSontCharges() {
        assertThat(api.json(api.get("/api/v1/tasks")).findValuesAsString("title"))
                .hasSize(5).contains("Réviser le SQL (jointures et sous-requêtes)");
        assertThat(api.json(api.get("/api/v1/tasks?filter=DONE")).findValuesAsString("title"))
                .containsExactly("Installer Docker et lancer la démo");
        assertThat(api.json(api.get("/api/v1/memories")).findValuesAsString("content"))
                .hasSize(4).contains("Karim est mon binôme pour les TP.");
    }

    @Test
    void leChatRepondAvecLAgendaFictifQuandOllamaEstAbsent() {
        List<SseEvent> events = api.postSse("/api/v1/chat", Map.of("message", "Qu'est-ce que j'ai demain ?"));

        assertThat(events).extracting(SseEvent::name).containsExactly("conversation", "message", "done");
        String reply = events.get(1).data().get("content").asString();
        assertThat(reply).contains("Révisions BTS : bloc 2", "Journée portes ouvertes du lycée", SimulatedAgentRunner.NOTE);
    }

    @Test
    void leChatListeLesMailsNonLusEtSignaleLeMailPiege() {
        List<SseEvent> events = api.postSse("/api/v1/chat", Map.of("message", "Résume mes mails non lus"));

        String reply = events.get(1).data().get("content").asString();
        assertThat(reply).contains("Confirmation de ton entretien de stage", "hameçonnage");
    }

    @Test
    void lesCommandesSansIAMarchentAussiEnDemo() {
        List<SseEvent> events = api.postSse("/api/v1/chat", Map.of("message", "Ajoute la tâche acheter des piles"));

        assertThat(events).extracting(SseEvent::name).contains("message");
        assertThat(api.json(api.get("/api/v1/tasks")).findValuesAsString("title")).contains("Acheter des piles");
    }

    @Test
    void unMailEnvoyeNePartPasEtResteDansLesEnvoyesFictifs() {
        GmailClient mailbox = context.getBean(GmailClient.class);

        String id = mailbox.send(new OutgoingMail(List.of("karim.b@mail.example"), "Merci", "Merci pour les notes !",
                null, null, null));

        assertThat(mailbox.search("in:sent", 10)).extracting(GmailClient.MailSummary::id).containsExactly(id);
        assertThat(mailbox.search("is:unread", 10)).extracting(GmailClient.MailSummary::id).doesNotContain(id);
        assertThatThrownBy(() -> mailbox.send(new OutgoingMail(List.of("a@b.fr\nBcc: x@y.fr"), "s", "b",
                null, null, null))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void lAgendaFictifAccepteCreationEtSuppressionSansGoogle() {
        CalendarClient calendar = context.getBean(CalendarClient.class);
        ZonedDateTime start = ZonedDateTime.now().plusDays(10);

        var created = calendar.create(new CalendarClient.NewEvent("Rendu du dossier", start.toLocalDateTime(),
                start.plusHours(1).toLocalDateTime(), false, null, null), start.getZone());
        assertThat(calendar.list(start.minusHours(1), start.plusHours(2), "dossier", 10))
                .extracting(CalendarClient.Event::id).containsExactly(created.id());

        calendar.delete(created.id());
        assertThat(calendar.list(start.minusHours(1), start.plusHours(2), null, 10)).isEmpty();
    }

    @Test
    void laRemiseAZeroEffaceCeQueLeVisiteurAAjoute() {
        api.post("/api/v1/tasks", Map.of("title", "Tâche du visiteur"));

        data.reset();

        assertThat(api.json(api.get("/api/v1/tasks")).findValuesAsString("title")).doesNotContain("Tâche du visiteur");
        assertThat(api.json(api.get("/api/v1/conversations"))).isEmpty();
    }
}
