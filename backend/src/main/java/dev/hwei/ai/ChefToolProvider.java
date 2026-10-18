package dev.hwei.ai;

import java.util.List;

/** Outils que le chef utilise lui-même, sans déléguer (ex. la mémoire). */
public interface ChefToolProvider {

    List<AgentTool> chefTools();
}
