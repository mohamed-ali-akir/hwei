package dev.hwei.assistant;

/**
 * Utilisé quand Claude est choisi sans clé d'API : Hwei reste utilisable (tâches, historique)
 * et explique comment activer l'IA au lieu de planter.
 */
public class OfflineAssistant implements Assistant {

    static final String AGENT = "hors-ligne";

    @Override
    public Reply respond(Request request, ProgressListener progress) {
        return new Reply("""
                Mon intelligence n'est pas encore branchée.
                Gratuit : mets HWEI_AI_PROVIDER=ollama dans le fichier .env (avec Ollama installé).
                Ou avec Claude : HWEI_AI_PROVIDER=anthropic et ANTHROPIC_API_KEY. Puis redémarre le serveur.""", AGENT);
    }
}
