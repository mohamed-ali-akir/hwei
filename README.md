# Hwei

**Assistant personnel IA pour PC** : on l'appelle d'un raccourci clavier, on lui parle en langage naturel, et une équipe d'agents IA (un chef et des spécialistes) gère l'agenda, les mails, les tâches et le PC.

> 🚧 En développement. Voir le [plan de la V1](docs/plan-v1.md).

## Fonctionnalités prévues (V1)

- 💬 **Barre de commande** façon Spotlight (`Alt + Espace`), en texte
- 🧠 **Agent chef** qui comprend la demande et délègue aux spécialistes
- 📅 **Agenda** et 📧 **Mails** (Google, OAuth 2.0), avec validation humaine avant toute action
- ✅ **Tâches et rappels**, avec un **brief du matin** au démarrage du PC
- 💻 **Contrôle du PC** : ouvrir un projet, lancer un serveur, depuis une liste blanche de commandes
- 🗂️ **Mémoire longue** (PostgreSQL + pgvector)

## Stack

| Couche | Technologies |
|---|---|
| Appli PC | Tauri 2 (Rust), React 19, TypeScript, Vite |
| Backend | Java 25, Spring Boot 4, Spring AI |
| IA | API Claude (Anthropic) |
| Données | PostgreSQL 17 + pgvector |
| Qualité | JUnit 5, Testcontainers, Vitest, Clippy, GitHub Actions |

Architecture détaillée : [docs/architecture.md](docs/architecture.md).

## Lancer le projet en local

**Prérequis** : JDK 25, Maven, Node 24+, Rust (stable), Docker Desktop.

```bash
cp .env.example .env
docker compose up -d                 # PostgreSQL (à partir du sprint 1)

cd backend && mvn spring-boot:run    # API sur http://localhost:8080

cd desktop && npm install
npm run tauri dev                    # appli PC (ou `npm run dev` pour le front seul)
```

## Tests

```bash
cd backend && mvn verify
cd desktop && npm test
```

## Structure

```
hwei/
├── backend/          API Spring Boot et agents IA
├── desktop/          appli PC Tauri + React
│   └── src-tauri/    partie native (Rust)
├── docs/             architecture, plan, décisions (ADR)
└── docker-compose.yml
```
