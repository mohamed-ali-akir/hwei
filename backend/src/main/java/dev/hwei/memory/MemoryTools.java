package dev.hwei.memory;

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
import org.springframework.stereotype.Component;

/** Outils de mémoire utilisés directement par le chef. */
@Component
class MemoryTools implements ChefToolProvider {

    private final MemoryService memory;

    MemoryTools(MemoryService memory) {
        this.memory = memory;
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
            try {
                var saved = memory.remember(input.requireString("fact", MemoryFact.CONTENT_MAX),
                        MemoryCategory.parse(input.optionalString("category", 20).orElse(null)));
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
                memory.forget(UUID.fromString(raw));
                return "Souvenir oublié.";
            } catch (IllegalArgumentException | NotFoundException e) {
                throw new ToolException("Aucun souvenir avec l'identifiant " + raw + " (utilise recall)");
            }
        }
    }
}
