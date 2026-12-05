# Journal des modifications

Format inspiré de [Keep a Changelog](https://keepachangelog.com/fr/1.1.0/) ; versions selon [SemVer](https://semver.org/lang/fr/).

## [1.0.0] - 2026-12-05

Première version publiée.

### Ajouté
- Backend Spring Boot 4 (Java 25) : persistance PostgreSQL (Flyway), sécurité par jeton, actions à confirmer, flux SSE.
- Agent chef et spécialistes : tâches et rappels, agenda et mails Google (OAuth 2.0 + PKCE), mémoire à recherche plein texte en français, actions sur le PC, brief du matin.
- IA locale et gratuite avec Ollama par défaut, Claude en option ; routeur d'intentions sans IA, dates en français comprises par le serveur, coûts, budget mensuel et plafond d'appels par message.
- Appli PC Tauri 2 (Rust + React) : raccourci global, zone de notification, liste blanche des actions PC, voix locale (Whisper, « Hey Hwei », appuyer pour parler) et réponses lues à voix haute.
- Appli iPhone SwiftUI : discussion, actions à confirmer, tâches, dictée, Siri et bouton Action.
- Démo locale en une commande (`docker-compose.demo.yml`, profil `demo` avec agenda, mails et IA simulés).
- Workflows GitHub Actions : CI, CI iOS, revue de sécurité automatique des PR, release avec empreintes SHA-256.
- Documentation : architecture, ADR, guides Google et iPhone, audit OWASP Top 10 et Top 10 LLM. Licence MIT.

### Sécurité
- Injection de prompt : contenus externes marqués non fiables, confirmations renforcées après une lecture externe.
- Jeton d'API de l'appli PC rangé dans le Gestionnaire d'identifiants et jamais rendu au JavaScript ; CSP stricte ; confirmation finale des actions PC dans une fenêtre native.
- Chiffrement des secrets AES-256-GCM (format v2 lié à la colonne, rotation de clé) ; Swagger désactivé par défaut.
- Dépendances corrigées (Spring Boot 4.1.3, rustls-webpki, etc.), actions GitHub épinglées par SHA, image PostgreSQL épinglée.

### Corrigé
- Nombreux défauts relevés par les audits des 29 novembre au 5 décembre 2026 (Gmail, agenda, dates en français, conversations, voix, iPhone, comptes rendus d'actions PC).

### Remarque
- L'installeur Windows n'est pas signé : SmartScreen affiche un avertissement au premier lancement.

[1.0.0]: https://github.com/mohamed-ali-akir/hwei/releases/tag/v1.0.0
