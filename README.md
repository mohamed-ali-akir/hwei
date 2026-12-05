# Hwei

**Assistant personnel IA pour PC et iPhone.** On l'appelle d'un raccourci clavier ou d'un « Hey Hwei », on lui parle en langage naturel, et une équipe d'agents IA (un **chef** et des **spécialistes**) gère l'agenda, les mails, les tâches et le PC. Toute action qui touche le monde extérieur attend ta confirmation.

[![CI](https://github.com/mohamed-ali-akir/hwei/actions/workflows/ci.yml/badge.svg)](https://github.com/mohamed-ali-akir/hwei/actions/workflows/ci.yml)

## Ce que fait Hwei

| | |
|---|---|
| 💬 **Discussion** | `Alt + Espace` depuis n'importe où ; étapes des agents et cartes d'action suivies en direct (SSE), réponse affichée d'un bloc |
| 🧠 **Agent chef** | comprend la demande, répond ou délègue à ses spécialistes |
| ✅ **Tâches** | ajout, échéances, rappels en notification Windows, jamais perdus si le PC est éteint |
| 📅 **Agenda** | Google Agenda : « qu'est-ce que j'ai demain ? », ajout ou suppression après confirmation |
| 📧 **Mails** | Gmail : résumé des non-lus, lecture, réponse dans le fil après relecture |
| 💻 **PC** | ouvre un projet dans VS Code ou lance un « mode dev » pris dans une liste blanche locale, ouvre une page web (http ou https) |
| 🗂️ **Mémoire** | retient ce que tu lui confies (recherche plein texte en français) ; tout est consultable et supprimable |
| ☀️ **Brief du matin** | agenda, tâches du jour, mails non lus, résumé IA facultatif |
| 🆓 **IA gratuite et locale** | Ollama (`qwen3.5:4b`) par défaut ; les commandes du quotidien sont traitées **sans IA** par un routeur d'intentions (0,1 s) ; Claude en option |
| 💶 **Coûts maîtrisés** | avec Claude : coût de chaque appel, budget mensuel bloquant, plafond d'appels par message |
| 🎙️ **Voix (PC)** | « Hey Hwei » ou raccourci maintenu, transcription **locale** par Whisper (0,5 s), réponses lues à voix haute |
| 📱 **iPhone** | appli SwiftUI sur le même serveur via Tailscale, dictée, Siri (« Demande à Hwei »), bouton Action, rappels locaux |

## Architecture

```
Appli PC (Tauri 2 : Rust + React)  ──HTTP + SSE──►  Backend (Spring Boot 4, Java 25)  ──►  PostgreSQL
  raccourcis, voix (Whisper local),                agent chef → spécialistes           (Flyway)
  liste blanche des actions PC          ┌───────►  tâches, mémoire, actions à confirmer
                                        │              │
Appli iPhone (SwiftUI) ──HTTPS Tailscale┘              ├──► Ollama local (défaut) ou API Claude
  dictée, Siri, bouton Action                          └──► Google Agenda / Gmail (OAuth 2.0 + PKCE)
```

Détails et schémas : [docs/architecture.md](docs/architecture.md) · Décisions : [docs/adr](docs/adr)

## Stack

| Couche | Technologies |
|---|---|
| Appli PC | Tauri 2 (Rust), React 19, TypeScript, Vite ; voix : whisper.cpp (`whisper-rs`), cpal |
| Appli iPhone | Swift, SwiftUI, Observation, App Intents, Speech, AVFoundation (iOS 17) |
| Backend | Java 25, Spring Boot 4 (MVC, Data JPA, Security, Validation, Actuator), Flyway |
| IA | Ollama (local, gratuit) ou API Claude (`anthropic-java`) ; routeur d'intentions ; dates en français analysées par le serveur |
| Données | PostgreSQL 17 (recherche plein texte `french`) |
| Intégrations | Google Agenda et Gmail (OAuth 2.0, PKCE, jeton chiffré AES-256-GCM) |
| Qualité | tests JUnit (PostgreSQL embarqué), Vitest, tests Rust (+ 1 scénario vocal réel), tests Swift sur Linux, Clippy, GitHub Actions, Dependabot |

## Démarrer

**Prérequis** : JDK 25, Node 24+, Rust stable (avec les outils C++ de Visual Studio sous Windows). Docker est facultatif.

1. **Configurer** : copie `.env.example` en `.env` à la racine et remplis au moins `HWEI_API_TOKEN` et `HWEI_ENCRYPTION_KEY` (les commandes pour les générer sont dans le fichier).

   **IA gratuite** : installe [Ollama](https://ollama.com), puis `ollama pull qwen3.5:4b` (3,3 Go). C'est le réglage par défaut. Pour Claude à la place : `HWEI_AI_PROVIDER=anthropic` et `ANTHROPIC_API_KEY`. Voir [ADR 0008](docs/adr/0008-ia-locale-et-routeur-d-intentions.md).

2. **Lancer le backend**, au choix :

   ```bash
   # avec Docker
   docker compose up -d
   cd backend && ./mvnw spring-boot:run

   # sans Docker : PostgreSQL embarqué, données conservées dans ~/.hwei/postgres
   cd backend && ./mvnw spring-boot:test-run -Dspring-boot.test-run.main-class=dev.hwei.LocalHweiApplication
   ```

   L'API écoute sur `http://127.0.0.1:8080`, uniquement en local. Documentation interactive : `/swagger-ui.html`, après avoir mis `HWEI_API_DOCS=true` dans `.env` (désactivée par défaut).

3. **Lancer l'appli PC** :

   ```bash
   cd desktop
   npm install
   npm run tauri dev
   ```

   Au premier lancement, colle la valeur de `HWEI_API_TOKEN` dans les réglages. Elle est rangée dans le Gestionnaire d'identifiants Windows.

4. **Google (facultatif)** : suis [docs/google.md](docs/google.md), puis clique sur « Connecter mon compte Google » dans les réglages.

5. **Voix (facultatif)** : dans les réglages de l'appli PC, choisis « Hey Hwei + raccourci » et télécharge le modèle (60 Mo). Prononce « hé ouéï » ; voir [ADR 0007](docs/adr/0007-voix-locale-avec-whisper.md). Pour compiler la partie native sous Windows, il faut CMake (fourni avec Visual Studio) et libclang (`pip install libclang`, puis `LIBCLANG_PATH`).

6. **iPhone (facultatif)** : suis [docs/iphone.md](docs/iphone.md) (Tailscale + SideStore, sans Mac).

## Tests

```bash
cd backend && ./mvnw verify              # unitaires + intégration sur un vrai PostgreSQL embarqué
cd desktop && npm test                   # front
cd desktop/src-tauri && cargo test       # partie native (dont la machine à états vocale)
cd ios/HweiCore && swift test            # cœur de l'appli iPhone (macOS ou Linux)
```

| Partie | Tests | Outil |
|---|---|---|
| Backend Spring Boot | 206 | Maven Surefire |
| Desktop React | 67 (11 fichiers) | Vitest |
| Desktop Rust/Tauri | 71 (1 ignoré) | `cargo test` |
| HweiCore Swift | 23 | `swift test` |

Source : journaux de la CI GitHub Actions sur `main`, le 04/12/2026.

Les agents sont testés contre un **faux serveur Anthropic** et un **faux Google** : la vraie boucle d'outils du SDK est exercée sans aucun appel payant.

## Sécurité, en bref

- API qui n'écoute que sur `127.0.0.1`, avec un jeton comparé en temps constant ; l'iPhone l'atteint par `tailscale serve` (HTTPS dans le réseau privé Tailscale, aucun port ouvert, [docs/iphone.md](docs/iphone.md)).
- **L'IA propose, l'humain valide** : envoi de mail, événement d'agenda, action sur le PC passent par une carte de confirmation ([ADR 0003](docs/adr/0003-validation-humaine-des-actions.md)) ; une action PC est confirmée une seconde fois dans une fenêtre native qui montre la commande exacte.
- Contenus externes (mails, agenda, brief) présentés au modèle comme **données non fiables** ; après leur lecture, mémoire et tâches passent aussi par une confirmation ; en-têtes MIME protégés contre l'injection.
- Le backend ne touche jamais au PC : l'appli revérifie chaque action (projets et profils contre sa **liste blanche locale**, pages limitées à `http` et `https`), lance les programmes **sans shell** avec des arguments en liste (seul un script `.cmd` ou `.bat`, comme `code`, passe par `cmd.exe`, avec les arguments échappés par Rust) et ouvre les pages dans le navigateur par défaut. Hors action confirmée, l'interface ne peut faire ouvrir que la page de connexion Google.
- Jeton Google chiffré en AES-256-GCM ; jeton de l'appli dans le coffre d'identifiants du système, joint aux requêtes par la partie Rust et jamais rendu à l'interface.

## Limites connues

- **Retour à une version antérieure du backend** : depuis la PR n°21 (30 novembre 2026), le jeton Google est rechiffré au format `v2` au premier démarrage, et une version antérieure ne sait plus le lire. Après un tel retour, reconnecte Google dans les réglages : le jeton est remplacé, rien d'autre n'est perdu ([ADR 0009](docs/adr/0009-format-v2-des-secrets-chiffres.md)).
- **Un seul compte Google** par backend (un seul utilisateur).

## Structure

```
hwei/
├── backend/            API Spring Boot, agents IA, intégrations
│   └── src/main/java/dev/hwei/
│       ├── ai/         moteur d'agents, chef, prompts
│       ├── action/     actions à confirmer (cycle de vie)
│       ├── task/ memory/ google/ pc/ briefing/   domaines et spécialistes
│       └── chat/ conversation/ events/ usage/ config/ crypto/
├── desktop/            appli PC
│   ├── src/            interface React (lib/ = logique testée)
│   └── src-tauri/      partie native Rust (réglages, secrets, actions PC, voix)
├── ios/                appli iPhone (projet XcodeGen)
│   ├── HweiCore/       package Swift testable (modèles, SSE, requêtes)
│   └── Hwei/           appli SwiftUI, Siri, dictée
└── docs/               architecture, ADR, plan, guide Google
```

## Feuille de route

Voir [docs/plan-v1.md](docs/plan-v1.md) : V1 (assistant PC), V2 (voix) et V3 (iPhone) réalisées ; prochaines étapes listées dans le plan.
