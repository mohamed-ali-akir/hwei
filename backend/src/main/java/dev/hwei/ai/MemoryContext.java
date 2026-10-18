package dev.hwei.ai;

/** Fournit au chef les souvenirs liés au message de l'utilisateur. */
public interface MemoryContext {

    MemoryContext NONE = message -> "";

    /** @return les souvenirs pertinents, une ligne par souvenir, ou une chaîne vide */
    String relevantMemories(String message);
}
