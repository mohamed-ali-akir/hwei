package dev.hwei.action;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hwei.common.ConflictException;
import dev.hwei.conversation.ChatMessage;
import dev.hwei.conversation.ConversationService;
import dev.hwei.support.IntegrationTest;
import dev.hwei.support.TestApi;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

@IntegrationTest
class ActionServiceIntegrationTest {

    static final List<Map<String, Object>> executed = new CopyOnWriteArrayList<>();

    @TestConfiguration
    static class Handlers {

        @Bean
        ActionHandler serverHandler() {
            return new ActionHandler() {
                @Override
                public String kind() {
                    return "test.server";
                }

                @Override
                public ActionExecutor executor() {
                    return ActionExecutor.SERVER;
                }

                @Override
                public String execute(Map<String, Object> payload) {
                    if (Boolean.TRUE.equals(payload.get("fail"))) {
                        throw new IllegalStateException("panne simulée");
                    }
                    executed.add(payload);
                    return "fait";
                }
            };
        }

        @Bean
        ActionHandler desktopHandler() {
            return new ActionHandler() {
                @Override
                public String kind() {
                    return "test.desktop";
                }

                @Override
                public ActionExecutor executor() {
                    return ActionExecutor.DESKTOP;
                }
            };
        }
    }

    @Autowired
    ActionService actions;

    @Autowired
    ConversationService conversations;

    @Autowired
    Environment environment;

    @BeforeEach
    void setUp() {
        executed.clear();
    }

    @Test
    void uneActionServeurNestExecuteeQuApresConfirmation() {
        var proposed = actions.propose(null, "test.server", "Envoyer un mail", Map.of("to", "a@b.fr"));

        assertThat(proposed.status()).isEqualTo(PendingAction.Status.PENDING);
        assertThat(executed).isEmpty();

        var done = actions.approve(proposed.id());

        assertThat(done.status()).isEqualTo(PendingAction.Status.EXECUTED);
        assertThat(done.result()).isEqualTo("fait");
        assertThat(executed).containsExactly(Map.of("to", "a@b.fr"));
    }

    @Test
    void uneActionNePeutPasEtreConfirmeeDeuxFois() {
        var proposed = actions.propose(null, "test.server", "Une fois", Map.of());
        actions.approve(proposed.id());

        assertThatThrownBy(() -> actions.approve(proposed.id())).isInstanceOf(ConflictException.class);
        assertThat(executed).hasSize(1);
    }

    @Test
    void uneActionRefuseeNEstJamaisExecutee() {
        var proposed = actions.propose(null, "test.server", "Refusée", Map.of());

        var rejected = actions.reject(proposed.id());

        assertThat(rejected.status()).isEqualTo(PendingAction.Status.REJECTED);
        assertThatThrownBy(() -> actions.approve(proposed.id())).isInstanceOf(ConflictException.class);
        assertThat(executed).isEmpty();
    }

    @Test
    void unEchecDExecutionEstEnregistreSansPropagerLErreur() {
        var proposed = actions.propose(null, "test.server", "Va échouer", Map.of("fail", true));

        var failed = actions.approve(proposed.id());

        assertThat(failed.status()).isEqualTo(PendingAction.Status.FAILED);
        assertThat(failed.result()).contains("panne simulée");
    }

    @Test
    void uneActionPcAttendLeCompteRenduDeLAppli() {
        var proposed = actions.propose(null, "test.desktop", "Ouvrir VS Code", Map.of("project", "hwei"));

        var approved = actions.approve(proposed.id());
        assertThat(approved.status()).isEqualTo(PendingAction.Status.APPROVED);
        assertThat(actions.approvedForDesktop()).extracting(PendingActionView::id).contains(proposed.id());

        var done = actions.reportDesktopResult(proposed.id(), true, "VS Code ouvert");

        assertThat(done.status()).isEqualTo(PendingAction.Status.EXECUTED);
        assertThat(actions.approvedForDesktop()).extracting(PendingActionView::id).doesNotContain(proposed.id());
    }

    @Test
    void unTypeDActionInconnuEstRefuse() {
        assertThatThrownBy(() -> actions.propose(null, "inconnu", "?", Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void leResultatEstNoteDansLaConversation() {
        var conversation = conversations.recordUserMessage(null, "Envoie le mail");
        var proposed = actions.propose(conversation.id(), "test.server", "Mail à Paul", Map.of());

        actions.approve(proposed.id());

        var history = conversations.recentHistory(conversation.id());
        assertThat(history.getLast().role()).isEqualTo(ChatMessage.Role.ASSISTANT);
        assertThat(history.getLast().content()).contains("Action effectuée : Mail à Paul");
    }

    @Test
    void lApiExposeLesActionsEnAttente() {
        var api = new TestApi(environment);
        var proposed = actions.propose(null, "test.server", "Via l'API", Map.of());

        var open = api.json(api.get("/api/v1/actions"));
        assertThat(open.findValuesAsString("id")).contains(proposed.id().toString());

        var approved = api.post("/api/v1/actions/" + proposed.id() + "/approve", Map.of());
        assertThat(approved.status()).isEqualTo(200);
        assertThat(api.post("/api/v1/actions/" + proposed.id() + "/approve", Map.of()).status()).isEqualTo(409);
    }
}
