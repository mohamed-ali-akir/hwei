# Plan de la V1 : Hwei sur PC

**Objectif de la V1** : un assistant texte sur PC, utilisé tous les jours, qui gère agenda, mails, tâches et quelques actions sur le PC, avec une équipe d'agents IA et une mémoire.

**État au 19 octobre 2026** : sprints 0 à 7 réalisés, sprint 8 en cours. Ce qui reste à faire est listé plus bas.

---

## Sprint 0 : socle ✅
- [x] Monorepo `backend/` + `desktop/` + `docs/`, CI GitHub Actions, ADR

## Sprint 1 : fondations du backend ✅
- [x] PostgreSQL + Spring Data JPA + Flyway (migrations versionnées)
- [x] Conversations et messages enregistrés
- [x] Erreurs au format RFC 9457 (`ProblemDetail`)
- [x] Spring Security, jeton d'API comparé en temps constant, écoute sur 127.0.0.1
- [x] Tests d'intégration sur PostgreSQL embarqué ([ADR 0005](adr/0005-postgresql-embarque-pour-les-tests.md))
- [x] OpenAPI / Swagger UI, Maven Wrapper

## Sprint 2 : vraie appli PC ✅
- [x] Raccourci global configurable (`Alt + Espace`)
- [x] Icône dans la zone de notification, fermeture vers la zone de notification, instance unique
- [x] Lancement au démarrage de Windows (discret), notifications Windows
- [x] Réglages : serveur, jeton (coffre Windows), raccourci, éditeur, projets, profils

## Sprint 3 : l'agent chef ✅
- [x] SDK Java officiel derrière `AgentRunner` ([ADR 0006](adr/0006-sdk-officiel-derriere-une-interface.md))
- [x] Chef qui délègue via `ask_<spécialiste>`, avancement poussé en SSE
- [x] Cache de prompt, effort par agent, repli automatique en cas de refus
- [x] Coût par appel, budget mensuel, plafond de 24 appels par message
- [x] Tests contre un faux serveur Anthropic

## Sprint 4 : Agenda et Mails ✅
- [x] OAuth 2.0 pour appli de bureau (PKCE, state à usage unique), jeton chiffré AES-256-GCM
- [x] Agent Agenda (lister, proposer un ajout ou une suppression)
- [x] Agent Mails (chercher, lire, proposer un envoi ou une réponse dans le fil)
- [x] Actions à confirmer ([ADR 0003](adr/0003-validation-humaine-des-actions.md)), contenu des mails traité comme non fiable

## Sprint 5 : tâches, rappels, brief ✅
- [x] Agent Tâches, rappels jamais perdus (marqués envoyés seulement une fois remis)
- [x] Brief du matin, sections indépendantes, résumé IA facultatif
- [ ] Règles personnalisées (« si un mail de mon tuteur arrive, préviens-moi »)

## Sprint 6 : agent PC ✅
- [x] Catalogue déclaré par l'appli (noms seulement), revérification par la liste blanche locale
- [x] Ouvrir un projet, lancer un profil (programmes sans shell), ouvrir une URL http(s)

## Sprint 7 : mémoire longue ✅
- [x] Recherche plein texte en français ([ADR 0004](adr/0004-memoire-recherche-plein-texte.md))
- [x] Souvenirs pertinents ajoutés au contexte du chef, outils remember / recall / forget
- [x] Page « Ce que Hwei sait de toi » (consulter, corriger, supprimer)

## Sprint 8 : finition et mise en avant 🚧
- [x] Dependabot, CI sur trois plateformes de build
- [x] Workflow de release : installeur Windows et jar du backend à chaque tag `v*` (à valider au premier tag)
- [x] Métriques Micrometer : appels, tokens et coût par agent (`/actuator/metrics`, authentifié)
- [ ] Captures d'écran et GIF de démo dans le README
- [ ] Mettre à jour le CV : Hwei remplace LoL Companion
- [ ] Tester avec une vraie clé Claude et un vrai compte Google, puis ajuster les prompts

---

## Après la V1
- **V2, la voix** : « Hey Hwei », reconnaissance vocale et synthèse vocale
- **V3, l'appli iPhone** (SwiftUI, installée via SideStore) branchée sur le même backend, avec le bouton Action
- **V4, de nouveaux agents** : budget, révisions BTS, maison connectée…
