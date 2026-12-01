# Architecture de Hwei

## Vue d'ensemble

```
┌──────────────────── PC Windows ─────────────────────┐
│ Appli Hwei (Tauri 2)                                 │
│  ┌──────────────────┐  invoke   ┌──────────────────┐ │
│  │ Interface React  │ ◄───────► │ Rust             │ │──► VS Code, docker, navigateur
│  │ chat, tâches,    │   (IPC)   │ réglages, coffre │ │    (liste blanche, sans shell)
│  │ mémoire, réglages│           │ actions PC       │ │
│  └──────────────────┘           └────────┬─────────┘ │
└──────────────────────────────────────────┼───────────┘
   HTTP + SSE, jeton du coffre, 127.0.0.1 │
┌──────────────────── Backend Spring Boot ─▼───────────┐
│ chat ─► RoutingAssistant : règles rapides (sans IA)  │
│           └─► ChefAssistant (Ollama ou Claude)       │
│           │ AgentRunner (boucle d'outils, SDK Claude)│
│           ├─ mémoire : remember / recall / forget    │
│           ├─ ask_taches ─► spécialiste Tâches        │
│           ├─ ask_agenda ─► spécialiste Agenda ──┐    │
│           ├─ ask_mails  ─► spécialiste Mails  ──┼──► Google (OAuth, PKCE)
│           └─ ask_pc     ─► spécialiste PC       │    │
│                                                 │    │
│ action ─► actions à confirmer (SERVER | DESKTOP)│    │
│ events ─► flux SSE vers l'appli (rappels, actions)   │
│ usage  ─► coûts et budget mensuel                    │
└───────────┬──────────────────────────────────────────┘
            ▼
        PostgreSQL (Flyway : V1 conversations … V7 contenu externe)
```

## Modules du backend

Le code est organisé **par domaine** (`dev.hwei.<domaine>`), chacun avec son entité, son service, son contrôleur et, si besoin, son agent spécialiste. Les classes internes au domaine restent package-private.

| Module | Rôle |
|---|---|
| `ai` | Moteur d'agents indépendant des domaines : `AgentTool`, `Specialist`, `AgentRunner`, `ChefAssistant`, prompts |
| `action` | Actions à confirmer : cycle de vie, exécution hors transaction, expiration, reprise |
| `chat`, `conversation` | Flux SSE d'un échange, historique |
| `events` | Diffusion temps réel vers l'appli PC (SSE + battement de cœur) |
| `task`, `memory`, `briefing` | Domaines internes |
| `google`, `crypto` | OAuth, API Agenda et Gmail, chiffrement des secrets |
| `pc` | Catalogue déclaré par l'appli et spécialiste PC |
| `usage` | Coût de chaque appel, budget mensuel |

Ajouter un spécialiste revient à déclarer un bean `Specialist` avec ses outils : le chef le découvre et obtient automatiquement un outil `ask_<nom>`.

## Un message, de bout en bout

1. L'appli envoie `POST /api/v1/chat`. Le backend enregistre le message et répond en **SSE** (`conversation`).
2. Sur un thread virtuel, le **chef** reçoit l'historique récent, les souvenirs pertinents et la date du jour.
3. Il répond directement ou appelle `ask_agenda`. Le spécialiste n'a que la consigne du chef (contexte court), ses outils et un effort réduit.
4. Chaque délégation est signalée à l'interface (`progress`). Une action proposée (`action`) s'affiche en carte de confirmation.
5. La réponse finale est enregistrée puis envoyée (`message`), et le flux se ferme (`done`). Si l'appli s'est déconnectée entre-temps, la réponse est quand même enregistrée.

**Garde-fous** : 8 étapes au maximum par agent, 24 appels au maximum par message tous agents confondus, budget mensuel vérifié avant chaque appel, délais réseau bornés.

## Cycle de vie d'une action

```
                 ┌─ approve ─► SERVER  : exécution ─► EXECUTED | FAILED
PENDING ─────────┤             DESKTOP : APPROVED ─ l'appli exécute ─► EXECUTED | FAILED
                 ├─ reject ──► REJECTED
                 └─ 24 h ────► EXPIRED
```

- Une action ne peut changer d'état qu'une fois (vérification d'état + verrou optimiste).
- Une action serveur s'exécute **hors transaction**. Si le serveur s'arrête en plein milieu, elle est marquée échouée au lieu d'être rejouée : mieux vaut ne pas envoyer deux fois le même mail.
- Le résultat est ajouté à la conversation, pour que l'agent le voie au tour suivant.

## Principes

1. **L'IA propose, l'humain valide** pour tout ce qui sort de Hwei ([ADR 0003](adr/0003-validation-humaine-des-actions.md)).
2. **Le backend ne touche jamais directement au PC** : l'appli revérifie contre sa liste blanche locale.
3. **Dégradation gracieuse** : sans clé d'API, sans Google ou sans appli PC, le reste fonctionne et chaque manque est expliqué.
4. **Cache de prompt** : outils triés, prompts système sans contenu variable (la date est placée dans le message).
5. **Une seule source de vérité de l'heure** : l'horloge injectée, à la microseconde comme PostgreSQL.

## Décisions (ADR)

- [0001 : Tauri plutôt qu'Electron](adr/0001-tauri-plutot-qu-electron.md)
- [0002 : backend séparé en Spring Boot](adr/0002-backend-spring-boot.md)
- [0003 : validation humaine des actions](adr/0003-validation-humaine-des-actions.md)
- [0004 : mémoire par recherche plein texte](adr/0004-memoire-recherche-plein-texte.md)
- [0005 : PostgreSQL embarqué pour les tests](adr/0005-postgresql-embarque-pour-les-tests.md)
- [0006 : SDK officiel derrière une interface](adr/0006-sdk-officiel-derriere-une-interface.md)
- [0007 : voix locale avec Whisper](adr/0007-voix-locale-avec-whisper.md)
- [0008 : IA locale gratuite et routeur d'intentions](adr/0008-ia-locale-et-routeur-d-intentions.md)
- [0009 : Format v2 des secrets chiffrés, sans retour automatique](adr/0009-format-v2-des-secrets-chiffres.md)
