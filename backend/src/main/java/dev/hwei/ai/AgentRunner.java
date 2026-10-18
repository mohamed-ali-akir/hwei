package dev.hwei.ai;

import java.util.List;

/** Fait tourner un agent jusqu'à sa réponse finale, en exécutant les outils qu'il demande. */
public interface AgentRunner {

    /**
     * @param history échanges précédents (peut être vide)
     * @param input   nouveau message à traiter
     * @return la réponse finale de l'agent, en texte
     * @throws dev.hwei.common.UserFacingException budget atteint, modèle indisponible, refus…
     */
    String run(AgentDefinition agent, List<Turn> history, String input, ToolContext context);
}
