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

## Télécharger

L'installeur Windows et le jar du backend sont joints à chaque [release](https://github.com/mohamed-ali-akir/hwei/releases) avec leurs empreintes SHA-256 (`SHA256SUMS-*.txt`).

1. Télécharge `Hwei_<version>_x64-setup.exe` (ou le `.msi`) depuis la dernière release.
2. Vérifie l'empreinte : `Get-FileHash .\Hwei_<version>_x64-setup.exe -Algorithm SHA256` doit donner la valeur du fichier `SHA256SUMS-windows.txt`.
3. Lance l'installeur. **Il n'est pas signé** (pas de certificat de signature de code) : Windows SmartScreen affiche « Windows a protégé votre ordinateur ». Clique sur « Informations complémentaires », puis « Exécuter quand même », seulement si l'empreinte correspond.
4. L'appli a besoin du backend (voir « Démarrer » ci-dessous) : `hwei-backend-<version>.jar` se lance avec `java -jar` (JDK 25) et une base PostgreSQL.

## Démo locale en une commande

Pour voir Hwei sans rien configurer, sans compte Google et sans clé d'API. Il suffit de Docker :

```bash
docker compose -f docker-compose.demo.yml up --build
```

Au bout d'une minute environ, l'API répond sur `http://127.0.0.1:8080`, et seulement sur ta machine. Le jeton de la démo est `demo-demo-demo-demo-demo-demo-demo-demo`.

- **Swagger UI** : ouvre `http://127.0.0.1:8080/swagger-ui.html`, clique sur « Authorize », colle le jeton, puis essaie `GET /api/v1/briefing` ou `POST /api/v1/chat`.
- **En ligne de commande** :

  ```bash
  curl -H "Authorization: Bearer demo-demo-demo-demo-demo-demo-demo-demo" http://127.0.0.1:8080/api/v1/briefing
  curl -N -H "Authorization: Bearer demo-demo-demo-demo-demo-demo-demo-demo" -H "Content-Type: application/json" \
       -d '{"message":"Qu'"'"'est-ce que j'"'"'ai demain ?"}' http://127.0.0.1:8080/api/v1/chat
  ```

- **Avec l'appli PC** (facultatif) : lance-la comme indiqué plus bas, garde l'adresse `http://127.0.0.1:8080` et colle le jeton de la démo dans les réglages.

**Ce qu'on y voit** :

| | |
|---|---|
| 📅 Agenda fictif | un cours, un entretien de stage et un match aujourd'hui ; des révisions et une journée portes ouvertes demain ; une épreuve blanche dans 4 jours |
| 📧 Boîte mail fictive | 6 mails, dont 4 non lus, et un mail piégé (« Action requise ») qui montre que le contenu d'un mail n'est jamais pris pour une consigne |
| ✅ Tâches et 🗂️ mémoire | 5 tâches en cours (dont des échéances aujourd'hui), 1 terminée, 4 souvenirs |
| ☀️ Brief du matin | `GET /api/v1/briefing` réunit agenda, tâches et mails non lus ; `?summary=true` ajoute le résumé |
| 💬 Discussion | « qu'est-ce que j'ai demain ? », « mes mails non lus », et les commandes traitées sans IA : « ajoute la tâche … », « rappelle-moi demain à 9h de … », « retiens que … » |

**L'IA** : si [Ollama](https://ollama.com) tourne sur ta machine avec le modèle `qwen3.5:4b`, la démo l'utilise : le vrai agent répond et propose des actions à confirmer. Sinon, les réponses sont **simulées** à partir de mots-clés, et le signalent. Autre adresse : `HWEI_DEMO_OLLAMA_URL=http://… docker compose -f docker-compose.demo.yml up`.

Pour que le conteneur atteigne Ollama :

- **Docker Desktop (Windows, macOS)** : en général rien à faire, Ollama reste sur `127.0.0.1`.
- **Linux** : fais écouter Ollama sur l'IP du pont Docker, pas sur toutes les interfaces. Cherche-la avec `ip -4 addr show docker0` (souvent `172.17.0.1`), puis lance `OLLAMA_HOST=172.17.0.1:11434 ollama serve`, après Docker, pour que l'interface existe. Ollama reste invisible du réseau local. Si un pare-feu filtre le trafic des conteneurs vers la machine (ufw par exemple), autorise seulement les réseaux Docker : `sudo ufw allow from 172.16.0.0/12 to any port 11434 proto tcp`.
- ⚠️ **N'utilise pas `OLLAMA_HOST=0.0.0.0`** sans pare-feu : Ollama n'a **aucune authentification**. Tout appareil du même réseau (wifi d'école, de résidence, de café…) pourrait alors s'en servir, télécharger ou supprimer des modèles et occuper ta machine. Si tu n'as pas le choix, bloque le port pour tout le reste : ajoute la règle `allow` ci-dessus, puis `sudo ufw deny 11434/tcp`. L'ordre compte : ufw applique la première règle qui correspond.

**Ce que la démo ne peut pas faire** (profil Spring `demo`, voir `backend/src/main/java/dev/hwei/demo`) :

- Aucun client Google n'est créé : agenda et mails sont en mémoire. Un mail « envoyé » ne part pas, il est rangé dans des envoyés fictifs. Connecter un vrai compte Google est refusé.
- Aucune API payante : le serveur refuse de démarrer si Claude est choisi ou si une clé Claude est fournie.
- Toutes les données sont fictives. Elles sont remises à zéro au démarrage et toutes les heures, et rien n'est conservé quand on arrête la démo : la base est en mémoire. Le serveur refuse de démarrer en mode démo sur une base qui ne s'appelle pas `hwei_demo`, pour ne jamais vider ta vraie base.
- Rien n'écoute hors de `127.0.0.1`. Ce n'est pas une démo publique, et le jeton est public.

Arrêt : `Ctrl+C`, puis `docker compose -f docker-compose.demo.yml down`.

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
- Audit OWASP Top 10 (2025) assisté par IA : [docs/OWASP.md](docs/OWASP.md), revue IA sur chaque PR.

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
│       ├── demo/       profil de démo : agenda, mails et IA simulés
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
