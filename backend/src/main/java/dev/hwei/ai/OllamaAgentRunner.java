package dev.hwei.ai;

import dev.hwei.common.Logs;
import dev.hwei.common.UserFacingException;
import dev.hwei.config.HweiProperties;
import dev.hwei.usage.TokenCounts;
import dev.hwei.usage.UsageService;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Boucle d'agent sur un modèle local servi par Ollama (API {@code /api/chat}, appels d'outils natifs).
 * Gratuit et privé : rien ne quitte le PC. Mêmes garde-fous que le moteur Claude
 * (plafond d'appels, étapes maximum, erreurs d'outils renvoyées au modèle).
 */
public class OllamaAgentRunner implements AgentRunner {

    private static final Logger log = LoggerFactory.getLogger(OllamaAgentRunner.class);
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };
    /** Qwen 3 peut écrire sa réflexion entre balises même quand on la désactive : on la retire de la réponse. */
    private static final Pattern THINKING = Pattern.compile("(?s)<think>.*?</think>");
    /** Appel d'outil écrit en texte (« {"name": "create_task", …} » ou balises) au lieu d'être exécuté. */
    private static final Pattern TEXTUAL_CALL = Pattern.compile("(?s)<tool_call>|\\{\\s*\"name\"\\s*:\\s*\"([a-z_]+)\"");
    static final String RETRY_HINT = "Tu as écrit un appel d'outil dans ta réponse au lieu de l'exécuter. "
            + "Utilise le mécanisme d'appel d'outils, ou réponds simplement en français sans outil.";

    private final HttpClient http;
    private final JsonMapper json;
    private final UsageService usage;
    private final HweiProperties.Ai.Ollama config;
    private final URI chatUri;
    private final Duration timeout;
    private final int maxIterations;

    public OllamaAgentRunner(HttpClient http, JsonMapper json, UsageService usage, HweiProperties.Ai ai) {
        this.http = http;
        this.json = json;
        this.usage = usage;
        this.config = ai.ollama();
        this.chatUri = URI.create(config.baseUrl().replaceAll("/+$", "") + "/api/chat");
        this.timeout = ai.requestTimeout();
        this.maxIterations = ai.maxToolIterations();
    }

    @Override
    public String run(AgentDefinition agent, List<Turn> history, String input, ToolContext context) {
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", agent.system()));
        for (Turn turn : Transcript.normalize(history, input)) {
            messages.add(Map.of("role", turn.role() == Turn.Role.USER ? "user" : "assistant", "content", turn.text()));
        }
        Map<String, AgentTool> toolsByName = agent.tools().stream()
                .collect(Collectors.toMap(AgentTool::name, Function.identity()));
        List<Map<String, Object>> tools = agent.tools().stream()
                .sorted(Comparator.comparing(AgentTool::name))
                .map(OllamaAgentRunner::toOllamaTool)
                .toList();

        boolean retried = false;
        for (int iteration = 0; iteration < maxIterations; iteration++) {
            context.calls().acquire();
            long started = System.nanoTime();
            JsonNode response = call(agent, messages, tools);
            log.debug("Ollama [{}] étape {} : {} ms, {} tokens lus, {} générés, chargement {} ms", agent.name(), iteration + 1,
                    (System.nanoTime() - started) / 1_000_000, response.path("prompt_eval_count").asLong(0),
                    response.path("eval_count").asLong(0), response.path("load_duration").asLong(0) / 1_000_000);
            usage.recordFree(context.conversationId(), agent.name(), "ollama/" + config.model(), new TokenCounts(
                    response.path("prompt_eval_count").asLong(0), response.path("eval_count").asLong(0), 0, 0));

            JsonNode message = response.path("message");
            JsonNode toolCalls = message.path("tool_calls");
            if (toolCalls.isArray() && !toolCalls.isEmpty()) {
                // La réponse de l'assistant est renvoyée telle quelle, suivie d'un résultat par appel d'outil.
                messages.add(json.convertValue(message, MAP));
                for (JsonNode call : toolCalls) {
                    String name = call.path("function").path("name").asString("");
                    ToolCalls.Result result = ToolCalls.execute(name, arguments(call.path("function").path("arguments")),
                            toolsByName, context, agent.name());
                    var toolMessage = new LinkedHashMap<String, Object>();
                    toolMessage.put("role", "tool");
                    toolMessage.put("tool_name", name);
                    toolMessage.put("content", result.error() ? "ERREUR : " + result.content() : result.content());
                    messages.add(toolMessage);
                }
                continue;
            }

            String text = THINKING.matcher(message.path("content").asString("")).replaceAll("").strip();
            if (!retried && looksLikeTextualToolCall(text, toolsByName)) {
                // Défaut connu des petits modèles : on le signale et on laisse une seconde chance.
                retried = true;
                log.debug("Appel d'outil écrit en texte par {}, nouvel essai", agent.name());
                messages.add(json.convertValue(message, MAP));
                messages.add(Map.of("role", "system", "content", RETRY_HINT));
                continue;
            }
            if ("length".equals(response.path("done_reason").asString(""))) {
                text = text + "\n\n(Réponse tronquée : elle dépassait la longueur maximale.)";
            }
            return text.isBlank() ? "Je n'ai rien à ajouter." : text;
        }
        log.warn("L'agent {} a dépassé {} étapes", agent.name(), maxIterations);
        throw new UserFacingException("La demande a demandé trop d'étapes. Essaie de la découper en plusieurs messages.");
    }

    static boolean looksLikeTextualToolCall(String text, Map<String, AgentTool> tools) {
        var matcher = TEXTUAL_CALL.matcher(text);
        while (matcher.find()) {
            if (matcher.group(1) == null || tools.containsKey(matcher.group(1))) {
                return true;
            }
        }
        return false;
    }

    /** Les arguments arrivent en objet JSON, ou parfois en chaîne contenant du JSON selon le modèle. */
    private Map<String, Object> arguments(JsonNode node) {
        try {
            if (node.isObject()) {
                return json.convertValue(node, MAP);
            }
            if (node.isString() && !node.asString().isBlank()) {
                return json.readValue(node.asString(), MAP);
            }
        } catch (RuntimeException e) {
            log.debug("Arguments d'outil illisibles : {}", Logs.body(String.valueOf(node)));
        }
        return Map.of();
    }

    private JsonNode call(AgentDefinition agent, List<Map<String, Object>> messages, List<Map<String, Object>> tools) {
        var body = new LinkedHashMap<String, Object>();
        body.put("model", config.model());
        body.put("messages", messages);
        if (!tools.isEmpty()) {
            body.put("tools", tools);
        }
        body.put("stream", false);
        body.put("think", config.think());
        body.put("keep_alive", config.keepAlive());
        body.put("options", Map.of("num_ctx", config.contextSize(), "num_predict", agent.model().maxTokens()));

        HttpRequest request = HttpRequest.newBuilder(chatUri)
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (HttpTimeoutException e) {
            throw new UserFacingException("Le modèle local met trop de temps à répondre. Réessaie, ou choisis un modèle plus léger.", e);
        } catch (ConnectException e) {
            throw new UserFacingException("Ollama ne répond pas. Lance l'application Ollama (ou « ollama serve »).", e);
        } catch (IOException e) {
            throw new UserFacingException("Échange impossible avec Ollama : " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UserFacingException("Réponse interrompue.", e);
        }
        if (response.statusCode() == 404 && response.body().contains("not found")) {
            throw new UserFacingException("Le modèle " + config.model() + " n'est pas installé. Lance « ollama pull "
                    + config.model() + " ».");
        }
        if (response.statusCode() >= 400) {
            log.error("Ollama a répondu {} pour l'agent {} : {}", response.statusCode(), agent.name(), Logs.body(response.body()));
            throw new UserFacingException("Le modèle local a renvoyé une erreur. Les détails sont dans les journaux du serveur.");
        }
        return json.readTree(response.body());
    }

    static Map<String, Object> toOllamaTool(AgentTool tool) {
        var parameters = new LinkedHashMap<>(tool.inputSchema());
        parameters.put("additionalProperties", false);
        return Map.of("type", "function", "function", Map.of(
                "name", tool.name(),
                "description", tool.description(),
                "parameters", parameters));
    }
}
