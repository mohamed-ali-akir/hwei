package dev.hwei.pc;

import dev.hwei.action.ActionExecutor;
import dev.hwei.action.ActionHandler;
import dev.hwei.action.ActionService;
import dev.hwei.action.PendingActionView;
import dev.hwei.ai.AgentTool;
import dev.hwei.ai.Schemas;
import dev.hwei.ai.Specialist;
import dev.hwei.ai.ToolContext;
import dev.hwei.ai.ToolException;
import dev.hwei.ai.ToolInput;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

/**
 * Agent « PC » : propose d'ouvrir un projet, de lancer un profil de travail ou d'ouvrir une page web.
 * Le backend ne touche jamais au PC : il crée une action {@link ActionExecutor#DESKTOP} que l'appli PC
 * exécute après confirmation, uniquement si elle figure dans sa propre liste blanche (ADR 0003).
 */
@Configuration
public class PcSpecialist {

    public static final String OPEN_PROJECT = "pc.open_project";
    public static final String RUN_PROFILE = "pc.run_profile";
    public static final String OPEN_URL = "pc.open_url";

    @Bean
    @Order(40)
    Specialist pcAgent(PcCatalog catalog, ActionService actions) {
        return new Agent(catalog, actions);
    }

    @Bean
    ActionHandler pcOpenProject() {
        return desktop(OPEN_PROJECT);
    }

    @Bean
    ActionHandler pcRunProfile() {
        return desktop(RUN_PROFILE);
    }

    @Bean
    ActionHandler pcOpenUrl() {
        return desktop(OPEN_URL);
    }

    private static ActionHandler desktop(String kind) {
        return new ActionHandler() {
            @Override
            public String kind() {
                return kind;
            }

            @Override
            public ActionExecutor executor() {
                return ActionExecutor.DESKTOP;
            }
        };
    }

    /** N'accepte que des URL http(s) absolues, sans identifiants intégrés. */
    static final int MAX_URL = 400;

    static String validateUrl(String raw) {
        try {
            URI uri = new URI(raw);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
            if (!scheme.equals("http") && !scheme.equals("https")) {
                throw new ToolException("Seules les adresses http et https peuvent être ouvertes");
            }
            if (uri.getHost() == null || uri.getUserInfo() != null) {
                throw new ToolException("Adresse invalide");
            }
            return uri.toString();
        } catch (URISyntaxException e) {
            throw new ToolException("Adresse invalide");
        }
    }

    static final class Agent implements Specialist {

        private final PcCatalog catalog;
        private final ActionService actions;

        Agent(PcCatalog catalog, ActionService actions) {
            this.catalog = catalog;
            this.actions = actions;
        }

        @Override
        public String name() {
            return "pc";
        }

        @Override
        public String label() {
            return "PC";
        }

        @Override
        public String purpose() {
            return "Agit sur le PC de l'utilisateur : ouvrir un projet dans l'éditeur, lancer un profil de travail "
                    + "(ex. « mode dev »), ouvrir une page web. Toujours après confirmation.";
        }

        @Override
        public String instructions() {
            return """
                    Commence toujours par list_pc_capabilities : tu ne peux utiliser que les projets et profils \
                    qui y figurent, avec leur nom exact. Si rien ne correspond, dis-le et explique que \
                    l'utilisateur peut en ajouter dans les réglages de l'appli PC.""";
        }

        @Override
        public List<AgentTool> tools() {
            return List.of(new ListCapabilities(), new ProposeOpenProject(), new ProposeRunProfile(), new ProposeOpenUrl());
        }

        private String propose(ToolContext context, String kind, String summary, Map<String, Object> payload) {
            PendingActionView action = actions.propose(context.conversationId(), kind, summary, payload);
            context.progress().onActionProposed(action);
            return "Proposition créée (" + action.id() + "), en attente de confirmation par l'utilisateur.";
        }

        private final class ListCapabilities implements AgentTool {

            @Override
            public String name() {
                return "list_pc_capabilities";
            }

            @Override
            public String description() {
                return "Liste les projets et profils de travail que l'appli PC autorise.";
            }

            @Override
            public Map<String, Object> inputSchema() {
                return Schemas.none();
            }

            @Override
            public String call(ToolInput input, ToolContext context) {
                PcCatalog.Snapshot snapshot = catalog.current();
                if (snapshot.updatedAt() == null) {
                    return "L'appli PC n'est pas connectée : aucune action sur le PC n'est possible pour l'instant.";
                }
                String projects = snapshot.projects().isEmpty() ? "(aucun)" : snapshot.projects().stream()
                        .map(p -> "- " + p.name() + (p.description() == null ? "" : " : " + p.description()))
                        .collect(Collectors.joining("\n"));
                String profiles = snapshot.profiles().isEmpty() ? "(aucun)" : snapshot.profiles().stream()
                        .map(p -> "- " + p.name() + (p.description() == null ? "" : " : " + p.description()))
                        .collect(Collectors.joining("\n"));
                return "Projets :\n" + projects + "\n\nProfils de travail :\n" + profiles;
            }
        }

        private final class ProposeOpenProject implements AgentTool {

            @Override
            public String name() {
                return "propose_open_project";
            }

            @Override
            public String description() {
                return "Propose d'ouvrir un projet de la liste dans l'éditeur de code.";
            }

            @Override
            public Map<String, Object> inputSchema() {
                return Schemas.object(Map.of("project", Schemas.string("Nom exact du projet")), List.of("project"));
            }

            @Override
            public String call(ToolInput input, ToolContext context) {
                String name = input.requireString("project", 64);
                var project = catalog.current().project(name)
                        .orElseThrow(() -> new ToolException("Projet inconnu : " + name + " (voir list_pc_capabilities)"));
                return propose(context, OPEN_PROJECT, "Ouvrir le projet « " + project.name() + " » dans l'éditeur",
                        Map.of("project", project.name()));
            }
        }

        private final class ProposeRunProfile implements AgentTool {

            @Override
            public String name() {
                return "propose_run_profile";
            }

            @Override
            public String description() {
                return "Propose de lancer un profil de travail (suite d'actions définie par l'utilisateur sur son PC).";
            }

            @Override
            public Map<String, Object> inputSchema() {
                return Schemas.object(Map.of("profile", Schemas.string("Nom exact du profil")), List.of("profile"));
            }

            @Override
            public String call(ToolInput input, ToolContext context) {
                String name = input.requireString("profile", 64);
                var profile = catalog.current().profile(name)
                        .orElseThrow(() -> new ToolException("Profil inconnu : " + name + " (voir list_pc_capabilities)"));
                return propose(context, RUN_PROFILE, "Lancer le profil « " + profile.name() + " »",
                        Map.of("profile", profile.name()));
            }
        }

        private final class ProposeOpenUrl implements AgentTool {

            @Override
            public String name() {
                return "propose_open_url";
            }

            @Override
            public String description() {
                return "Propose d'ouvrir une page web (http ou https) dans le navigateur.";
            }

            @Override
            public Map<String, Object> inputSchema() {
                return Schemas.object(Map.of("url", Schemas.string("Adresse complète, ex. https://…")), List.of("url"));
            }

            @Override
            public String call(ToolInput input, ToolContext context) {
                if (catalog.current().updatedAt() == null) {
                    throw new ToolException("L'appli PC n'est pas connectée");
                }
                // Assez court pour que la carte de confirmation (500 caractères) montre l'adresse en entier,
                // avec le site en clair : on ne confirme pas une adresse dont la fin serait cachée.
                String url = validateUrl(input.requireString("url", MAX_URL));
                return propose(context, OPEN_URL, "Ouvrir " + url + " (site : " + URI.create(url).getHost() + ")",
                        Map.of("url", url));
            }
        }
    }
}
