package dev.hwei.pc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hwei.action.ActionExecutor;
import dev.hwei.action.ActionService;
import dev.hwei.action.PendingAction;
import dev.hwei.ai.AgentTool;
import dev.hwei.ai.Specialist;
import dev.hwei.ai.ToolContext;
import dev.hwei.ai.ToolException;
import dev.hwei.ai.ToolInput;
import dev.hwei.support.IntegrationTest;
import dev.hwei.support.TestApi;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;

@IntegrationTest
class PcIntegrationTest {

    @Autowired
    List<Specialist> specialists;

    @Autowired
    ActionService actions;

    @Autowired
    Environment environment;

    TestApi api;

    @BeforeEach
    void setUp() {
        api = new TestApi(environment);
        api.put("/api/v1/pc/catalog", Map.of(
                "projects", List.of(Map.of("name", "StagePilot", "description", "Laravel")),
                "profiles", List.of(Map.of("name", "mode dev"))));
    }

    private AgentTool tool(String name) {
        return specialists.stream().filter(s -> s.name().equals("pc")).findFirst().orElseThrow()
                .tools().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void lAgentNePeutProposerQueCeQueLAppliADeclare() {
        assertThat(tool("list_pc_capabilities").call(new ToolInput(Map.of()), ToolContext.background()))
                .contains("StagePilot").contains("mode dev");

        assertThatThrownBy(() -> tool("propose_open_project").call(new ToolInput(Map.of("project", "C:\\Windows")),
                ToolContext.background())).isInstanceOf(ToolException.class).hasMessageContaining("inconnu");
    }

    @Test
    void ouvrirUnProjetEstUneActionPcAConfirmer() {
        tool("propose_open_project").call(new ToolInput(Map.of("project", "stagepilot")), ToolContext.background());

        var pending = actions.listOpen().stream().filter(a -> a.kind().equals("pc.open_project")).findFirst().orElseThrow();
        assertThat(pending.executor()).isEqualTo(ActionExecutor.DESKTOP);
        assertThat(pending.payload()).containsEntry("project", "StagePilot");
        assertThat(actions.approve(pending.id()).status()).isEqualTo(PendingAction.Status.APPROVED);
    }

    @Test
    void seulesLesAdressesWebSontAcceptees() {
        for (String url : List.of("file:///C:/Windows/System32", "javascript:alert(1)", "https://user:pw@site.fr",
                "ms-settings:privacy")) {
            assertThatThrownBy(() -> PcSpecialist.validateUrl(url)).as(url).isInstanceOf(ToolException.class);
        }
        assertThat(PcSpecialist.validateUrl("https://docs.spring.io/spring-boot/")).startsWith("https://");
    }

    @Test
    void laCarteDeConfirmationMontreLAdresseEntiereEtLeSite() {
        String url = "https://site-legitime.fr/" + "a".repeat(300) + "?suite=https://pirate.example";

        tool("propose_open_url").call(new ToolInput(Map.of("url", url)), ToolContext.background());

        var pending = actions.listOpen().stream().filter(a -> a.kind().equals("pc.open_url")).findFirst().orElseThrow();
        assertThat(pending.summary()).contains(url).endsWith("(site : site-legitime.fr)");

        // Une adresse trop longue pour être lue en entier sur la carte est refusée.
        assertThatThrownBy(() -> tool("propose_open_url").call(new ToolInput(Map.of(
                "url", "https://site.fr/" + "a".repeat(PcSpecialist.MAX_URL))), ToolContext.background()))
                .isInstanceOf(ToolException.class);
    }

    @Test
    void unCatalogueAvecDesNomsDangereuxEstRefuse() {
        var response = api.put("/api/v1/pc/catalog", Map.of(
                "projects", List.of(Map.of("name", "a & del C:\\*")), "profiles", List.of()));

        assertThat(response.status()).isEqualTo(400);
    }

    @Test
    void unCatalogueAvecUnElementNulEstRefuseSansErreurServeur() {
        var projects = new java.util.ArrayList<Object>();
        projects.add(null);

        var response = api.put("/api/v1/pc/catalog", Map.of("projects", projects, "profiles", List.of()));

        assertThat(response.status()).isEqualTo(400);
    }
}
