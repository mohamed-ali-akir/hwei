package dev.hwei.ai;

import java.util.List;

/**
 * Un agent spécialiste (agenda, mails, tâches, PC…). L'agent chef le voit comme un outil
 * {@code ask_<name>} et lui délègue les demandes de son domaine.
 */
public interface Specialist {

    /** Identifiant court en minuscules, ex. {@code agenda}. */
    String name();

    /** Nom affiché à l'utilisateur pendant que le spécialiste travaille, ex. « Agenda ». */
    String label();

    /** Pour le chef : ce que sait faire ce spécialiste et quand lui déléguer. */
    String purpose();

    /** Consignes propres au domaine, ajoutées aux règles communes. */
    String instructions();

    List<AgentTool> tools();
}
