package dev.hwei.memory;

import dev.hwei.action.ActionExecutor;
import dev.hwei.action.ActionHandler;
import dev.hwei.action.ActionService;
import dev.hwei.action.PendingActionView;
import dev.hwei.ai.AgentTool;
import dev.hwei.ai.ChefToolProvider;
import dev.hwei.ai.Schemas;
import dev.hwei.ai.ToolContext;
import dev.hwei.ai.ToolException;
import dev.hwei.ai.ToolInput;
import dev.hwei.common.NotFoundException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Outils de mémoire utilisés directement par le chef.
 *
 * <p>Un souvenir est relu à chaque message suivant : s'il venait d'une consigne cachée dans un mail, elle
 * resterait active pour toujours. Dès qu'un contenu externe a été lu pendant le message, remember et forget
 * deviennent donc des propositions que l'utilisateur confirme, comme l'envoi d'un mail.
 */
@Configuration
class MemoryTools implements ChefToolProvider {

    static final String REMEMBER = "memory.remember";
    static final String FORGET = "memory.forget";

    private final MemoryService memory;
    private final ActionService actions;

    MemoryTools(MemoryService memory, ActionService actions) {
        this.memory = memory;
        this.actions = actions;
    }

    @Bean
    static ActionHandler memoryRememberHandler(MemoryService memory) {
        return new ActionHandler() {
            @Override
            public String kind() {
                return REMEMBER;
            }

            @Override
            public ActionExecutor executor() {
                return ActionExecutor.SERVER;
            }

            @Override
            public String execute(Map<String, Object> payload) {
                var saved = memory.remember((String) payload.get("fact"),
                        MemoryCategory.parse((String) payload.get("category")));
                return "Retenu : " + saved.content();
            }
        };
    }

    @Bean
    static ActionHandler memoryForgetHandler(MemoryService memory) {
        return new ActionHandler() {
            @Override
            public String kind() {
                return FORGET;
            }

            @Override
            public ActionExecutor executor() {
                return ActionExecutor.SERVER;
            }

            @Override
            public String execute(Map<String, Object> payload) {
                memory.forget(UUID.fromString((String) payload.get("memoryId")));
                return "Souvenir oublié.";
            }
        };
    }

    private String propose(ToolContext context, String kind, String summary, Map<String, Object> payload) {
        PendingActionView action = actions.propose(context.conversationId(), kind, summary, payload);
        context.progress().onActionProposed(action);
        return "Un contenu externe a été lu dans ce message : proposition créée (" + action.id()
                + "), en attente de confirmation par l'utilisateur.";
    }

    @Override
    public List<AgentTool> chefTools() {
        return List.of(new Remember(), new Recall(), new Forget());
    }

    private static String format(MemoryService.MemoryView m) {
        return "- [" + m.id() + "] (" + m.category().name().toLowerCase() + ") " + m.content();
    }

    private final class Remember implements AgentTool {

        @Override
        public String name() {
            return "remember";
        }

        @Override
        public String description() {
            return "Retient un fait durable sur l'utilisateur (préférence, personne, projet, études). "
                    + "Une phrase autonome et précise, ex. « Son tuteur de stage s'appelle M. Durand ». "
                    + "Ne retiens jamais de mot de passe, de numéro de carte ou de donnée de santé.";
        }

        @Override
        public Map<String, Object> inputSchema() {
            return Schemas.object(Map.of(
                    "fact", Schemas.string("Le fait à retenir, en une phrase"),
                    "category", Schemas.enumeration("Catégorie",
                            List.of("preference", "personne", "projet", "etudes", "autre"))), List.of("fact"));
        }

        @Override
        public String call(ToolInput input, ToolContext context) {
            String fact = input.requireString("fact", MemoryFact.CONTENT_MAX);
            MemoryCategory category = MemoryCategory.parse(input.optionalString("category", 20).orElse(null));
            if (context.externalContentRead()) {
                return propose(context, REMEMBER, "Retenir : « " + fact + " »",
                        Map.of("fact", fact, "category", category.name()));
            }
            try {
                var saved = memory.remember(fact, category);
                return "Retenu : " + saved.content();
            } catch (IllegalArgumentException | IllegalStateException e) {
                throw new ToolException(e.getMessage(), e);
            }
        }
    }

    private final class Recall implements AgentTool {

        @Override
        public String name() {
            return "recall";
        }

        @Override
        public String description() {
            return "Cherche dans la mémoire les faits liés à des mots-clés.";
        }

        @Override
        public Map<String, Object> inputSchema() {
            return Schemas.object(Map.of("query", Schemas.string("Mots-clés, ex. « tuteur stage »")), List.of("query"));
        }

        @Override
        public String call(ToolInput input, ToolContext context) {
            var found = memory.search(input.requireString("query", 300), 10);
            return found.isEmpty() ? "Aucun souvenir correspondant."
                    : found.stream().map(MemoryTools::format).collect(Collectors.joining("\n"));
        }
    }

    private final class Forget implements AgentTool {

        @Override
        public String name() {
            return "forget";
        }

        @Override
        public String description() {
            return "Oublie un souvenir quand l'utilisateur le demande ou qu'il est devenu faux "
                    + "(identifiant donné par recall).";
        }

        @Override
        public Map<String, Object> inputSchema() {
            return Schemas.object(Map.of("memory_id", Schemas.string("Identifiant du souvenir")), List.of("memory_id"));
        }

        @Override
        public String call(ToolInput input, ToolContext context) {
            String raw = input.requireString("memory_id", 40);
            try {
                UUID id = UUID.fromString(raw);
                if (context.externalContentRead()) {
                    var fact = memory.get(id);
                    return propose(context, FORGET, "Oublier : « " + fact.content() + " »",
                            Map.of("memoryId", id.toString()));
                }
                memory.forget(id);
                return "Souvenir oublié.";
            } catch (IllegalArgumentException | NotFoundException e) {
                throw new ToolException("Aucun souvenir avec l'identifiant " + raw + " (utilise recall)");
            }
        }
    }
}
