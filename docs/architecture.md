# Architecture de Hwei

## Vue d'ensemble

```
┌──────────────── PC Windows ─────────────────┐
│                                             │
│  Appli Hwei (Tauri)                         │
│  ┌───────────────┐   commandes   ┌────────┐ │
│  │ Front React   │ ◄───────────► │ Rust   │ │──► VS Code, Docker, navigateur…
│  │ (barre, chat) │    (IPC)      │ natif  │ │    (liste blanche)
│  └──────┬────────┘               └────────┘ │
│         │ HTTP + SSE (streaming)            │
└─────────┼───────────────────────────────────┘
          ▼
┌──────────────── Backend Spring Boot ────────┐
│  /api/v1/chat                               │
│     │                                       │
│     ▼                                       │
│  Agent CHEF ── choisit et délègue ──┐       │
│     ├─ Agent Agenda   (Google Calendar)     │
│     ├─ Agent Mails    (Gmail)               │
│     ├─ Agent Tâches   (rappels, brief)      │
│     ├─ Agent PC       (renvoie une action   │
│     │                  à exécuter côté PC)  │
│     └─ Mémoire        (pgvector)            │
│                                             │
│  Planificateur ──► notifications proactives │
└──────────────┬──────────────────────────────┘
               ▼
        PostgreSQL + pgvector
```

## Principes

1. **L'IA propose, l'humain valide.** Toute action à effet de bord (envoyer un mail, créer un événement, lancer une commande sur le PC) est d'abord présentée dans l'interface et n'est exécutée qu'après confirmation.
2. **Le backend ne touche jamais directement au PC.** L'agent PC renvoie une *intention* (`open_project`, `start_docker`…). C'est l'appli Tauri qui l'exécute, et uniquement si elle figure dans sa liste blanche.
3. **Les secrets restent locaux.** Clés API dans `.env` (jamais commité), jetons OAuth chiffrés en base.
4. **Le bon modèle pour la bonne tâche.** Un modèle léger pour router et résumer, un modèle plus puissant seulement quand le chef en a besoin. Le coût de chaque requête est enregistré.
5. **Le backend sert plusieurs clients.** L'appli iPhone (SwiftUI) viendra se brancher sur la même API après la V1.

## Décisions (ADR)

- [0001 : Tauri plutôt qu'Electron](adr/0001-tauri-plutot-qu-electron.md)
- [0002 : backend séparé en Spring Boot](adr/0002-backend-spring-boot.md)
- [0003 : validation humaine des actions](adr/0003-validation-humaine-des-actions.md)
