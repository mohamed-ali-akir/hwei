package dev.hwei.ai;

import dev.hwei.config.HweiProperties;
import java.util.HashSet;
import java.util.List;

/**
 * @param name   identifiant court (journalisation, suivi des coûts)
 * @param system consignes système, stables d'un appel à l'autre pour profiter du cache de prompt
 */
public record AgentDefinition(String name, String system, List<AgentTool> tools, HweiProperties.Ai.Model model) {

    public AgentDefinition {
        tools = List.copyOf(tools);
        var names = new HashSet<String>();
        for (AgentTool tool : tools) {
            if (!tool.name().matches("[a-z][a-z0-9_]{0,63}")) {
                throw new IllegalArgumentException("Nom d'outil invalide : " + tool.name());
            }
            if (!names.add(tool.name())) {
                throw new IllegalArgumentException("Outil en double pour l'agent " + name + " : " + tool.name());
            }
        }
    }
}
