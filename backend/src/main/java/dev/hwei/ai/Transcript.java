package dev.hwei.ai;

import java.util.ArrayList;
import java.util.List;

/**
 * Met l'historique en forme pour l'API : rôles alternés, commençant et finissant par l'utilisateur.
 * L'historique stocké peut contenir deux messages d'assistant de suite (ex. compte rendu d'une action),
 * ou un message utilisateur resté sans réponse après une erreur : on fusionne plutôt que d'échouer.
 */
final class Transcript {

    private Transcript() {
    }

    static List<Turn> normalize(List<Turn> history, String input) {
        List<Turn> merged = new ArrayList<>();
        for (Turn turn : history) {
            if (turn.text() == null || turn.text().isBlank()) {
                continue;
            }
            if (merged.isEmpty() && turn.role() == Turn.Role.ASSISTANT) {
                continue;
            }
            append(merged, turn);
        }
        append(merged, new Turn(Turn.Role.USER, input));
        return merged;
    }

    private static void append(List<Turn> turns, Turn turn) {
        if (!turns.isEmpty() && turns.getLast().role() == turn.role()) {
            Turn last = turns.removeLast();
            turns.add(new Turn(last.role(), last.text() + "\n\n" + turn.text()));
        } else {
            turns.add(turn);
        }
    }
}
