package dev.hwei.ai;

import java.util.Map;

/**
 * Un outil qu'un agent peut appeler. Les outils de lecture s'exécutent directement ;
 * les outils d'action ne font que <b>proposer</b> une action via le service des actions (ADR 0003).
 */
public interface AgentTool {

    /** Nom technique unique, en snake_case (ex. {@code list_events}). */
    String name();

    /** Description destinée au modèle : quand et comment utiliser l'outil. */
    String description();

    /** JSON Schema des paramètres (voir {@link Schemas}). */
    Map<String, Object> inputSchema();

    /**
     * @return le résultat, en texte, renvoyé au modèle
     * @throws ToolException erreur prévue, renvoyée au modèle pour qu'il corrige ou explique
     */
    String call(ToolInput input, ToolContext context);
}
