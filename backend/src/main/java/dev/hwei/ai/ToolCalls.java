package dev.hwei.ai;

import dev.hwei.common.UserFacingException;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Exécution d'un appel d'outil demandé par le modèle, commune à tous les moteurs (Claude, Ollama…).
 * Une erreur d'outil ne fait jamais échouer la réponse : elle est renvoyée au modèle pour qu'il
 * corrige ou l'explique à l'utilisateur.
 */
final class ToolCalls {

    private static final Logger log = LoggerFactory.getLogger(ToolCalls.class);
    static final int MAX_RESULT_CHARS = 50_000;

    private ToolCalls() {
    }

    record Result(String content, boolean error) {
    }

    static Result execute(String name, Map<String, Object> input, Map<String, AgentTool> tools, ToolContext context,
                          String agentName) {
        AgentTool tool = tools.get(name);
        if (tool == null) {
            return new Result("Outil inconnu : " + name, true);
        }
        try {
            return new Result(truncate(tool.call(new ToolInput(input), context)), false);
        } catch (ToolException e) {
            return new Result(e.getMessage(), true);
        } catch (UserFacingException e) {
            // Budget atteint, plafond d'appels… : on arrête toute la réponse, pas seulement l'outil.
            throw e;
        } catch (RuntimeException e) {
            log.error("L'outil {} de l'agent {} a échoué", name, agentName, e);
            return new Result("Erreur interne de l'outil. Ne réessaie pas ; explique-le à l'utilisateur.", true);
        }
    }

    static String truncate(String output) {
        if (output == null) {
            return "";
        }
        return output.length() <= MAX_RESULT_CHARS
                ? output
                : output.substring(0, MAX_RESULT_CHARS) + "\n[… résultat tronqué]";
    }
}
