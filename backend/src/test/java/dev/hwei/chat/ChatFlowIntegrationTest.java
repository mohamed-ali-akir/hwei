package dev.hwei.chat;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hwei.support.IntegrationTest;
import dev.hwei.support.TestApi;
import dev.hwei.support.TestApi.SseEvent;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;

@IntegrationTest
class ChatFlowIntegrationTest {

    @Autowired
    Environment environment;

    TestApi api;

    @BeforeEach
    void setUp() {
        api = new TestApi(environment);
    }

    @Test
    void unMessageCreeUneConversationEtRecoitUneReponse() {
        List<SseEvent> events = api.postSse("/api/v1/chat", Map.of("message", "Qu'est-ce que j'ai demain ?"));

        assertThat(events).extracting(SseEvent::name).containsExactly("conversation", "message", "done");
        String conversationId = events.getFirst().data().get("id").asString();
        assertThat(events.getFirst().data().get("title").asString()).isEqualTo("Qu'est-ce que j'ai demain ?");
        assertThat(events.get(1).data().get("role").asString()).isEqualTo("ASSISTANT");

        var messages = api.json(api.get("/api/v1/conversations/" + conversationId + "/messages"));
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0).get("content").asString()).isEqualTo("Qu'est-ce que j'ai demain ?");
    }

    @Test
    void laSuiteDUneConversationEstAjouteeALaMemeConversation() {
        String id = api.postSse("/api/v1/chat", Map.of("message", "Premier message"))
                .getFirst().data().get("id").asString();

        List<SseEvent> second = api.postSse("/api/v1/chat", Map.of("conversationId", id, "message", "Deuxième"));

        assertThat(second.getFirst().data().get("id").asString()).isEqualTo(id);
        assertThat(api.json(api.get("/api/v1/conversations/" + id + "/messages"))).hasSize(4);
    }

    @Test
    void uneLongueConversationMontreSesDerniersMessagesDansLOrdre() {
        String id = api.postSse("/api/v1/chat", Map.of("message", "Premier message"))
                .getFirst().data().get("id").asString();
        api.postSse("/api/v1/chat", Map.of("conversationId", id, "message", "Deuxième"));
        api.postSse("/api/v1/chat", Map.of("conversationId", id, "message", "Troisième"));

        var latest = api.json(api.get("/api/v1/conversations/" + id + "/messages?limit=3"));

        // 6 messages en tout : la limite garde les plus récents (pas les plus anciens), du plus ancien au plus récent.
        assertThat(latest).hasSize(3);
        assertThat(latest.get(1).get("content").asString()).isEqualTo("Troisième");
        assertThat(latest.get(0).get("role").asString()).isEqualTo("ASSISTANT");
        assertThat(latest.get(2).get("role").asString()).isEqualTo("ASSISTANT");
    }

    @Test
    void unMessageVideEstRefuseAvecUnProblemDetail() {
        var response = api.post("/api/v1/chat", Map.of("message", "   "));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.contentType()).contains("application/problem+json");
    }

    @Test
    void uneConversationInconnueRenvoie404() {
        var response = api.post("/api/v1/chat",
                Map.of("conversationId", "00000000-0000-0000-0000-000000000000", "message", "Salut"));

        assertThat(response.status()).isEqualTo(404);
    }

    @Test
    void supprimerUneConversationSupprimeSesMessages() {
        String id = api.postSse("/api/v1/chat", Map.of("message", "À supprimer"))
                .getFirst().data().get("id").asString();

        assertThat(api.delete("/api/v1/conversations/" + id).status()).isEqualTo(204);
        assertThat(api.get("/api/v1/conversations/" + id + "/messages").status()).isEqualTo(404);
    }
}
