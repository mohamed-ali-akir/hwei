# Hwei

**Assistant personnel IA pour PC.** On l'appelle d'un raccourci clavier, on lui parle en langage naturel, et une équipe d'agents IA (un **chef** et des **spécialistes**) gère l'agenda, les mails, les tâches et le PC. Toute action qui touche le monde extérieur attend ta confirmation.

[![CI](https://github.com/mohamed-ali-akir/hwei/actions/workflows/ci.yml/badge.svg)](https://github.com/mohamed-ali-akir/hwei/actions/workflows/ci.yml)

## Ce que fait Hwei

| | |
|---|---|
| 💬 **Discussion** | `Alt + Espace` depuis n'importe où, réponse en direct (SSE) |
| 🧠 **Agent chef** | comprend la demande, répond ou délègue à ses spécialistes |
| ✅ **Tâches** | ajout, échéances, rappels en notification Windows, jamais perdus si le PC est éteint |
| 📅 **Agenda** | Google Agenda : « qu'est-ce que j'ai demain ? », ajout ou suppression après confirmation |
| 📧 **Mails** | Gmail : résumé des non-lus, lecture, réponse dans le fil après relecture |
| 💻 **PC** | ouvre un projet dans VS Code, lance un « mode dev », ouvre une page, depuis une liste blanche locale |
| 🗂️ **Mémoire** | retient ce que tu lui confies (recherche plein texte en français) ; tout est consultable et supprimable |
| ☀️ **Brief du matin** | agenda, tâches du jour, mails non lus, résumé IA facultatif |
| 💶 **Coûts maîtrisés** | coût de chaque appel enregistré, budget mensuel bloquant, plafond d'appels par message |

## Architecture

```
Appli PC (Tauri 2 : Rust + React)  ──HTTP + SSE──►  Backend (Spring Boot 4, Java 25)  ──►  PostgreSQL
  raccourci, zone de notification,                 agent chef → spécialistes           (Flyway)
  liste blanche des actions PC                     tâches, mémoire, actions à confirmer
                                                       │
                                                       ├──► API Claude (SDK Java officiel)
                                                       └──► Google Agenda / Gmail (OAuth 2.0 + PKCE)
```

Détails et schémas : [docs/architecture.md](docs/architecture.md) · Décisions : [docs/adr](docs/adr)

## Stack

| Couche | Technologies |
|---|---|
| Appli PC | Tauri 2 (Rust), React 19, TypeScript, Vite |
| Backend | Java 25, Spring Boot 4 (MVC, Data JPA, Security, Validation, Actuator), Flyway |
| IA | API Claude via `anthropic-java`, boucle d'outils, cache de prompt |
| Données | PostgreSQL 17 (recherche plein texte `french`) |
| Intégrations | Google Agenda et Gmail (OAuth 2.0, PKCE, jeton chiffré AES-256-GCM) |
| Qualité | 78 tests JUnit (PostgreSQL embarqué), 23 tests Vitest, 16 tests Rust, Clippy, GitHub Actions, Dependabot |

## Démarrer

**Prérequis** : JDK 25, Node 24+, Rust stable (avec les outils C++ de Visual Studio sous Windows). Docker est facultatif.

1. **Configurer** : copie `.env.example` en `.env` à la racine et remplis au moins `HWEI_API_TOKEN` et `HWEI_ENCRYPTION_KEY` (les commandes pour les générer sont dans le fichier). Ajoute `ANTHROPIC_API_KEY` pour activer l'IA. Sans clé, Hwei fonctionne en mode dégradé.

2. **Lancer le backend**, au choix :

   ```bash
   # avec Docker
   docker compose up -d
   cd backend && ./mvnw spring-boot:run

   # sans Docker : PostgreSQL embarqué, données conservées dans ~/.hwei/postgres
   cd backend && ./mvnw spring-boot:test-run -Dspring-boot.test-run.main-class=dev.hwei.LocalHweiApplication
   ```

   L'API écoute sur `http://127.0.0.1:8080`, uniquement en local. Documentation interactive : `/swagger-ui.html`.

3. **Lancer l'appli PC** :

   ```bash
   cd desktop
   npm install
   npm run tauri dev
   ```

   Au premier lancement, colle la valeur de `HWEI_API_TOKEN` dans les réglages. Elle est rangée dans le Gestionnaire d'identifiants Windows.

4. **Google (facultatif)** : suis [docs/google.md](docs/google.md), puis clique sur « Connecter mon compte Google » dans les réglages.

## Tests

```bash
cd backend && ./mvnw verify              # unitaires + intégration sur un vrai PostgreSQL embarqué
cd desktop && npm test                   # front
cd desktop/src-tauri && cargo test       # partie native
```

Les agents sont testés contre un **faux serveur Anthropic** et un **faux Google** : la vraie boucle d'outils du SDK est exercée sans aucun appel payant.

## Sécurité, en bref

- API accessible seulement depuis la machine (`127.0.0.1`) et avec un jeton comparé en temps constant.
- **L'IA propose, l'humain valide** : envoi de mail, événement d'agenda, action sur le PC passent par une carte de confirmation ([ADR 0003](docs/adr/0003-validation-humaine-des-actions.md)).
- Contenus externes (mails) présentés au modèle comme **données non fiables** ; en-têtes MIME protégés contre l'injection.
- Le backend ne touche jamais au PC : l'appli revérifie chaque action contre sa **liste blanche locale** et lance les programmes **sans shell**.
- Jeton Google chiffré en AES-256-GCM ; jeton de l'appli dans le coffre d'identifiants du système.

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
│   └── src-tauri/      partie native Rust (réglages, secrets, actions PC)
└── docs/               architecture, ADR, plan, guide Google
```

## Feuille de route

Voir [docs/plan-v1.md](docs/plan-v1.md). Ensuite : la voix (« Hey Hwei »), puis une appli iPhone en SwiftUI sur le même backend.
