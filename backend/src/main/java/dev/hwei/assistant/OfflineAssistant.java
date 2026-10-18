package dev.hwei.assistant;

/**
 * Utilisé quand aucune clé d'API n'est configurée : Hwei reste utilisable (tâches, historique)
 * et explique comment activer l'IA au lieu de planter.
 */
public class OfflineAssistant implements Assistant {

    static final String AGENT = "hors-ligne";

    @Override
    public Reply respond(Request request, ProgressListener progress) {
        return new Reply("""
                Mon intelligence n'est pas encore branchée : aucune clé d'API Claude n'est configurée.
                Ajoute ANTHROPIC_API_KEY dans le fichier .env puis redémarre le serveur.""", AGENT);
    }
}
