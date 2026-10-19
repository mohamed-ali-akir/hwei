package dev.hwei.intent;

import dev.hwei.assistant.Assistant;
import dev.hwei.assistant.ProgressListener;
import java.util.Optional;

/**
 * Une demande simple traitée par des règles, sans appel au modèle : instantané et sans consommer
 * la carte graphique. Une intention ne répond que si elle a compris avec certitude ; sinon elle
 * renvoie vide et la demande passe à l'IA.
 */
public interface QuickIntent {

    /**
     * @param text message nettoyé (sans « Hey Hwei » ni ponctuation finale)
     */
    Optional<Assistant.Reply> handle(String text, Assistant.Request request, ProgressListener progress);
}
