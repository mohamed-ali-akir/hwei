# Plan de la V1 : Hwei sur PC

**Objectif de la V1** : un assistant texte sur PC, utilisé tous les jours, qui gère agenda, mails, tâches et quelques actions sur le PC, avec une équipe d'agents IA et une mémoire.

**Durée estimée** : environ 18 semaines en parallèle des cours (8 à 10 h par semaine).

La voix (« Hey Hwei ») et l'appli iPhone viennent **après** la V1.

---

## Sprint 0 : socle ✅ (fait)
- [x] Monorepo `backend/` + `desktop/` + `docs/`
- [x] Spring Boot 4 (Java 25) avec `POST /api/v1/chat` en mode écho et healthcheck Actuator
- [x] Tauri 2 + React 19 + TypeScript : fenêtre de chat, indicateur « en ligne »
- [x] Tests : JUnit (backend), Vitest (front)
- [x] CI GitHub Actions : Maven, front, Clippy sous Windows
- [x] Docker Compose PostgreSQL + pgvector, ADR, README

## Sprint 1 : fondations du backend (2 semaines)
- [ ] Ajouter le Maven Wrapper (`mvn wrapper:wrapper`)
- [ ] PostgreSQL + Spring Data JPA + **Flyway** (migrations versionnées)
- [ ] Entités `Conversation` et `Message` : l'historique est sauvegardé
- [ ] Gestion d'erreurs propre (`ProblemDetail`, RFC 9457)
- [ ] Sécurité : Spring Security + jeton d'API local (un seul utilisateur pour l'instant)
- [ ] Tests d'intégration avec **Testcontainers** (vrai Postgres en CI)
- [ ] Documentation de l'API avec OpenAPI / Swagger UI

**Terminé quand** : je redémarre le backend et retrouve mes conversations.

## Sprint 2 : vraie appli PC (2 semaines)
- [ ] Raccourci global **`Alt + Espace`** pour afficher ou masquer Hwei (plugin `global-shortcut`)
- [ ] Fenêtre sans bordure, centrée, masquée quand elle perd le focus (style Spotlight)
- [ ] Icône dans la zone de notifications (tray) avec un menu Ouvrir / Quitter
- [ ] Lancement au démarrage de Windows (plugin `autostart`)
- [ ] Notifications Windows (plugin `notification`)
- [ ] Page Réglages (URL du backend, raccourci)

**Terminé quand** : Hwei se lance avec Windows et s'ouvre en moins d'une seconde avec `Alt + Espace`.

## Sprint 3 : l'agent chef (3 semaines)
- [ ] Intégration de **Spring AI** avec l'API Claude
- [ ] **Agent chef** : il comprend la demande, répond directement ou délègue à un agent spécialiste (tool calling)
- [ ] **Streaming** de la réponse mot par mot (Server-Sent Events) jusqu'à l'interface
- [ ] Choix du modèle : léger par défaut, plus puissant si la tâche l'exige
- [ ] Suivi des **coûts** : tokens et prix enregistrés par requête, total du mois affiché
- [ ] Tests des agents avec un faux modèle (pas d'appel payant en CI)

**Terminé quand** : je discute avec Hwei, et il sait dire « je ne sais pas encore faire ça ».

## Sprint 4 : agents Agenda et Mails (3 semaines)
- [ ] **OAuth 2.0 Google** pour une appli de bureau (PKCE + redirection locale)
- [ ] Jetons chiffrés en base
- [ ] Agent Agenda : « qu'est-ce que j'ai demain ? », « ajoute un créneau révision jeudi 18 h »
- [ ] Agent Mails : résumé des non-lus, recherche, brouillon de réponse
- [ ] **Actions en attente** (ADR 0003) : carte de confirmation dans l'interface avant toute création ou envoi
- [ ] Protection contre l'injection de prompt dans le contenu des mails

**Terminé quand** : je planifie ma semaine et je trie mes mails sans ouvrir Gmail.

## Sprint 5 : tâches, rappels et proactivité (2 semaines)
- [ ] Agent Tâches : créer, lister, terminer (« rappelle-moi de rendre le TP mardi »)
- [ ] Planificateur (Spring `@Scheduled`) pour les rappels, qui envoie une notification Windows
- [ ] **Brief du matin** à l'ouverture du PC : cours ou événements, tâches du jour, mails importants
- [ ] Règles personnalisées (« si un mail de mon tuteur arrive, préviens-moi »)

**Terminé quand** : Hwei me prévient de lui-même au bon moment.

## Sprint 6 : agent PC (2 semaines)
- [ ] Commandes Tauri en Rust dans une **liste blanche** : ouvrir un projet dans VS Code, `docker compose up`, ouvrir une URL, ouvrir un dossier
- [ ] Le backend renvoie une intention, et l'appli PC demande confirmation puis l'exécute
- [ ] Profils de travail (« mode dev » ouvre VS Code, Docker et le navigateur sur localhost)
- [ ] Journal des commandes exécutées

**Terminé quand** : « prépare mon environnement StagePilot » ouvre tout ce qu'il faut.

## Sprint 7 : mémoire longue (2 semaines)
- [ ] Extraction des faits importants des conversations (« je suis en BTS SIO », « mon tuteur s'appelle… »)
- [ ] Embeddings stockés dans **pgvector** (modèle d'embeddings à choisir : API dédiée ou modèle local)
- [ ] Le chef récupère les souvenirs pertinents avant de répondre (RAG)
- [ ] Page « Ce que Hwei sait de moi » : consulter, corriger, supprimer (RGPD)

**Terminé quand** : Hwei se souvient de ce que je lui ai dit la semaine dernière.

## Sprint 8 : finition et mise en avant (2 semaines)
- [ ] Observabilité : logs structurés, métriques (Micrometer), traces OpenTelemetry
- [ ] Installeur Windows (`.msi`) généré automatiquement par GitHub Actions à chaque release
- [ ] README avec GIF de démo, schéma et chiffres (tests, coût moyen par requête)
- [ ] Analyse de code (SonarCloud) et badge de couverture
- [ ] Mise à jour du CV : Hwei remplace LoL Companion

**Terminé quand** : je l'utilise au quotidien et je peux le montrer en entretien en 2 minutes.

---

## Après la V1
- **V2, la voix** : « Hey Hwei », reconnaissance vocale et synthèse vocale
- **V3, l'appli iPhone** (SwiftUI, installée via SideStore) branchée sur le même backend, avec le bouton Action
- **V4, de nouveaux agents** : budget, révisions BTS, maison connectée…
