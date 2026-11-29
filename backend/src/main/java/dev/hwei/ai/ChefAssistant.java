package dev.hwei.ai;

import dev.hwei.assistant.Assistant;
import dev.hwei.assistant.ProgressListener;
import dev.hwei.config.HweiProperties;
import dev.hwei.conversation.ChatMessage;
import java.time.Clock;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * L'agent chef : il répond lui-même ou délègue à ses spécialistes, chacun exposé comme un outil
 * {@code ask_<nom>}. Un spécialiste ne voit que la consigne du chef, pas toute la conversation :
 * son contexte reste petit, donc rapide et peu coûteux.
 */
public class ChefAssistant implements Assistant {

    static final String AGENT = "chef";
    private static final Logger log = LoggerFactory.getLogger(ChefAssistant.class);

    private final AgentRunner runner;
    private final Clock clock;
    private final MemoryContext memory;
    private final HweiProperties.Ai config;
    private final List<Specialist> specialists;
    private final List<AgentTool> chefTools;
    /** Définition avec délégation : fixe. */
    private final AgentDefinition delegating;
    /** Définitions du mode direct, par combinaison de spécialistes disponibles (stables pour le cache). */
    private final Map<List<String>, AgentDefinition> direct = new ConcurrentHashMap<>();

    public ChefAssistant(AgentRunner runner, List<Specialist> specialists, List<AgentTool> chefTools,
                         MemoryContext memory, HweiProperties.Ai config, Clock clock) {
        this.runner = runner;
        this.clock = clock;
        this.memory = memory;
        this.config = config;
        this.specialists = List.copyOf(specialists);
        this.chefTools = List.copyOf(chefTools);
        if (config.delegates()) {
            List<AgentTool> tools = new ArrayList<>(chefTools);
            for (Specialist specialist : specialists) {
                var definition = new AgentDefinition(AGENT + ">" + specialist.name(), Prompts.specialist(specialist),
                        specialist.tools(), config.specialist());
                tools.add(new DelegationTool(specialist, definition));
            }
            this.delegating = new AgentDefinition(AGENT, Prompts.chef(specialists), tools, config.chef());
            log.info("Agent chef : délègue à {} spécialistes", specialists.size());
        } else {
            this.delegating = null;
            log.info("Agent chef : mode direct (outils des spécialistes disponibles, sans délégation)");
        }
    }

    /** En mode direct, seuls les outils des spécialistes utilisables maintenant sont proposés au modèle. */
    AgentDefinition definition() {
        if (delegating != null) {
            return delegating;
        }
        List<Specialist> usable = specialists.stream().filter(ChefAssistant::isAvailable).toList();
        List<String> key = usable.stream().map(Specialist::name).toList();
        return direct.computeIfAbsent(key, k -> {
            List<AgentTool> tools = new ArrayList<>(chefTools);
            usable.forEach(specialist -> tools.addAll(specialist.tools()));
            return new AgentDefinition(AGENT, Prompts.direct(usable), tools, config.chef());
        });
    }

    private static boolean isAvailable(Specialist specialist) {
        try {
            return specialist.available();
        } catch (RuntimeException e) {
            log.warn("Disponibilité inconnue pour {} : {}", specialist.name(), e.getMessage());
            return false;
        }
    }

    @Override
    public Reply respond(Request request, ProgressListener progress) {
        List<Turn> history = request.history().stream()
                .map(h -> new Turn(h.role() == ChatMessage.Role.USER ? Turn.Role.USER : Turn.Role.ASSISTANT, h.content()))
                .toList();
        String memories = "";
        try {
            memories = memory.relevantMemories(request.message());
        } catch (RuntimeException e) {
            // La mémoire est un bonus : on répond quand même sans elle.
            log.warn("Impossible de charger les souvenirs", e);
        }
        String input = Prompts.withContext(ZonedDateTime.now(clock), memories, request.message());
        var context = new ToolContext(request.conversationId(), progress);
        if (request.externalContentRead()) {
            // Une réponse précédente a pu recopier une consigne piégée : elle est dans l'historique,
            // donc les écritures de ce message passent aussi par une confirmation.
            context.markExternalContent();
        }
        String text = runner.run(definition(), history, input, context);
        return new Reply(text, AGENT, context.externalContentRead());
    }

    /** Outil du chef qui fait travailler un spécialiste sur une consigne. */
    private final class DelegationTool implements AgentTool {

        private final Specialist specialist;
        private final AgentDefinition definition;

        DelegationTool(Specialist specialist, AgentDefinition definition) {
            this.specialist = specialist;
            this.definition = definition;
        }

        @Override
        public String name() {
            return "ask_" + specialist.name();
        }

        @Override
        public String description() {
            return "Délègue à l'agent " + specialist.label() + ". " + specialist.purpose()
                    + " Donne une consigne complète et autonome : il ne voit pas la conversation.";
        }

        @Override
        public Map<String, Object> inputSchema() {
            return Schemas.object(Map.of("instruction", Schemas.string(
                    "La tâche à réaliser, avec toutes les précisions utiles (dates, noms, contraintes)")),
                    List.of("instruction"));
        }

        @Override
        public String call(ToolInput input, ToolContext context) {
            String instruction = input.requireString("instruction", 4000);
            context.progress().onProgress(specialist.label(), instruction);
            String withDate = Prompts.withContext(ZonedDateTime.now(clock), "", instruction);
            String report = runner.run(definition, List.of(), withDate, context);
            // Un compte rendu rédigé après la lecture d'un mail ou d'un agenda peut recopier une consigne
            // piégée : le chef le reçoit alors encadré comme non fiable, comme le contenu d'origine.
            return context.externalContentRead() ? Untrusted.wrap("agent_" + specialist.name(), report) : report;
        }
    }
}
