package dev.hwei.action;

/** Qui exécute l'action une fois confirmée. */
public enum ActionExecutor {
    /** Le backend (envoyer un mail, créer un événement…). */
    SERVER,
    /** L'appli PC, qui vérifie l'action contre sa propre liste blanche (ouvrir un projet…). */
    DESKTOP
}
