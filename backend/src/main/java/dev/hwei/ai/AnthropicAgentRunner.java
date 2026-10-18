package dev.hwei.ai;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.BadRequestException;
import com.anthropic.errors.PermissionDeniedException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.errors.UnauthorizedException;
import com.anthropic.models.messages.CacheControlEphemeral;
import com.anthropic.models.messages.ContentBlock;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.TextBlockParam;
import com.anthropic.models.messages.Tool;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.anthropic.models.messages.ToolUseBlock;
import com.anthropic.models.messages.Usage;
import com.fasterxml.jackson.core.type.TypeReference;
import dev.hwei.common.UserFacingException;
import dev.hwei.config.HweiProperties;
import dev.hwei.usage.TokenCounts;
import dev.hwei.usage.UsageService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Boucle d'agent sur l'API Messages : appel → outils demandés → résultats → appel… jusqu'à la réponse finale.
 *
 * <p>Points d'attention :
 * <ul>
 *   <li>la réponse de l'assistant est renvoyée telle quelle ({@link Message#toParam()}), blocs de réflexion compris ;</li>
 *   <li>tous les résultats d'outils d'un tour partent dans <b>un seul</b> message utilisateur ;</li>
 *   <li>la liste d'outils est triée et le prompt système stable, pour que le cache de prompt fonctionne ;</li>
 *   <li>le budget est vérifié avant chaque appel, et le coût enregistré après.</li>
 * </ul>
 */
public class AnthropicAgentRunner implements AgentRunner, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(AnthropicAgentRunner.class);
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };
    static final int MAX_TOOL_RESULT_CHARS = 50_000;
    static final String FALLBACK_BETA = "server-side-fallback-2026-07-01";

    private final AnthropicClient client;
    private final UsageService usage;
    private final int maxIterations;
    private final boolean refusalFallback;

    public AnthropicAgentRunner(AnthropicClient client, UsageService usage, HweiProperties.Ai config) {
        this.client = client;
        this.usage = usage;
        this.maxIterations = config.maxToolIterations();
        this.refusalFallback = config.refusalFallback();
    }

    @Override
    public void close() {
        client.close();
    }

    @Override
    public String run(AgentDefinition agent, List<Turn> history, String input, ToolContext context) {
        List<MessageParam> messages = new ArrayList<>();
        for (Turn turn : Transcript.normalize(history, input)) {
            messages.add(MessageParam.builder()
                    .role(turn.role() == Turn.Role.USER ? MessageParam.Role.USER : MessageParam.Role.ASSISTANT)
                    .content(turn.text())
                    .build());
        }
        Map<String, AgentTool> toolsByName = agent.tools().stream()
                .collect(Collectors.toMap(AgentTool::name, Function.identity()));
        List<Tool> tools = agent.tools().stream()
                .sorted(Comparator.comparing(AgentTool::name))
                .map(AnthropicAgentRunner::toSdkTool)
                .toList();

        for (int iteration = 0; iteration < maxIterations; iteration++) {
            context.calls().acquire();
            usage.ensureBudgetAvailable();
            Message response = call(agent, messages, tools);
            recordUsage(agent, context, response);

            StopReason stop = response.stopReason().orElse(StopReason.END_TURN);
            if (StopReason.REFUSAL.equals(stop)) {
                throw new UserFacingException("Je ne peux pas traiter cette demande.");
            }
            if (StopReason.TOOL_USE.equals(stop)) {
                messages.add(response.toParam());
                messages.add(executeTools(response, toolsByName, context, agent.name()));
                continue;
            }
            String text = text(response);
            if (StopReason.MAX_TOKENS.equals(stop)) {
                text = text + "\n\n(Réponse tronquée : elle dépassait la longueur maximale.)";
            }
            return text.isBlank() ? "Je n'ai rien à ajouter." : text;
        }
        log.warn("L'agent {} a dépassé {} étapes", agent.name(), maxIterations);
        throw new UserFacingException("La demande a demandé trop d'étapes. Essaie de la découper en plusieurs messages.");
    }

    private Message call(AgentDefinition agent, List<MessageParam> messages, List<Tool> tools) {
        MessageCreateParams.Builder params = MessageCreateParams.builder()
                .model(agent.model().model())
                .maxTokens(agent.model().maxTokens())
                .systemOfTextBlockParams(List.of(TextBlockParam.builder().text(agent.system()).build()))
                // Cache automatique du préfixe (outils + système + historique) d'un appel à l'autre.
                .cacheControl(CacheControlEphemeral.builder().build())
                .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.of(agent.model().effort())).build())
                .messages(messages);
        tools.forEach(params::addTool);
        if (refusalFallback) {
            // En cas de refus par les filtres de sécurité, l'API relance elle-même sur un modèle adapté.
            params.putAdditionalHeader("anthropic-beta", FALLBACK_BETA)
                    .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"));
        }
        try {
            return client.messages().create(params.build());
        } catch (UnauthorizedException | PermissionDeniedException e) {
            throw new UserFacingException("La clé d'API Claude est refusée. Vérifie ANTHROPIC_API_KEY.", e);
        } catch (RateLimitException e) {
            throw new UserFacingException("Le service IA est très sollicité. Réessaie dans une minute.", e);
        } catch (BadRequestException e) {
            log.error("Requête refusée par l'API pour l'agent {} : {}", agent.name(), e.getMessage());
            throw new UserFacingException("La requête au modèle a été refusée. Les détails sont dans les journaux du serveur.", e);
        } catch (AnthropicServiceException | AnthropicIoException e) {
            log.warn("Service IA indisponible pour l'agent {} : {}", agent.name(), e.getMessage());
            throw new UserFacingException("Le service IA ne répond pas pour le moment. Réessaie dans un instant.", e);
        }
    }

    private MessageParam executeTools(Message response, Map<String, AgentTool> tools, ToolContext context,
                                      String agentName) {
        List<ContentBlockParam> results = new ArrayList<>();
        for (ContentBlock block : response.content()) {
            if (!block.isToolUse()) {
                continue;
            }
            ToolUseBlock use = block.asToolUse();
            ToolResultBlockParam.Builder result = ToolResultBlockParam.builder().toolUseId(use.id());
            AgentTool tool = tools.get(use.name());
            if (tool == null) {
                result.content("Outil inconnu : " + use.name()).isError(true);
            } else {
                try {
                    Map<String, Object> input = use._input().convert(MAP);
                    String output = tool.call(new ToolInput(input), context);
                    result.content(truncate(output));
                } catch (ToolException e) {
                    result.content(e.getMessage()).isError(true);
                } catch (UserFacingException e) {
                    throw e;
                } catch (RuntimeException e) {
                    log.error("L'outil {} de l'agent {} a échoué", use.name(), agentName, e);
                    result.content("Erreur interne de l'outil. Ne réessaie pas ; explique-le à l'utilisateur.").isError(true);
                }
            }
            results.add(ContentBlockParam.ofToolResult(result.build()));
        }
        return MessageParam.builder().role(MessageParam.Role.USER).contentOfBlockParams(results).build();
    }

    private void recordUsage(AgentDefinition agent, ToolContext context, Message response) {
        Usage u = response.usage();
        var tokens = new TokenCounts(u.inputTokens(), u.outputTokens(),
                u.cacheReadInputTokens().orElse(0L), u.cacheCreationInputTokens().orElse(0L));
        usage.record(context.conversationId(), agent.name(), response.model().asString(), tokens);
    }

    private static String text(Message response) {
        return response.content().stream()
                .flatMap(block -> block.text().stream())
                .map(textBlock -> textBlock.text())
                .collect(Collectors.joining("\n"))
                .strip();
    }

    private static String truncate(String output) {
        if (output == null) {
            return "";
        }
        return output.length() <= MAX_TOOL_RESULT_CHARS
                ? output
                : output.substring(0, MAX_TOOL_RESULT_CHARS) + "\n[… résultat tronqué]";
    }

    @SuppressWarnings("unchecked")
    static Tool toSdkTool(AgentTool tool) {
        Map<String, Object> schema = tool.inputSchema();
        var properties = Tool.InputSchema.Properties.builder();
        ((Map<String, Object>) schema.getOrDefault("properties", Map.of()))
                .forEach((name, definition) -> properties.putAdditionalProperty(name, JsonValue.from(definition)));
        return Tool.builder()
                .name(tool.name())
                .description(tool.description())
                .inputSchema(Tool.InputSchema.builder()
                        .properties(properties.build())
                        .required((List<String>) schema.getOrDefault("required", List.of()))
                        .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                        .build())
                .build();
    }
}
