# Connecter Google (Agenda et Gmail)

Hwei utilise ton propre client OAuth Google : tes données ne passent par aucun serveur tiers.

## 1. Créer le projet et activer les API

1. Va sur [console.cloud.google.com](https://console.cloud.google.com/) et crée un projet (ex. « Hwei »).
2. Dans **API et services → Bibliothèque**, active **Google Calendar API** et **Gmail API**.

## 2. Écran de consentement

1. Dans **API et services → Écran de consentement OAuth**, choisis le type **Externe**.
2. Renseigne le nom (« Hwei ») et ton adresse.
3. Dans **Utilisateurs test**, ajoute ton adresse Gmail. Tant que l'appli reste en mode test, seuls ces comptes peuvent se connecter, ce qui suffit pour un usage personnel.

Hwei demande ces autorisations :

| Autorisation | Pourquoi |
|---|---|
| `calendar.events` | lire et, après ta confirmation, créer ou supprimer des événements |
| `gmail.readonly` | chercher et lire tes mails |
| `gmail.send` | envoyer un mail, uniquement après ta confirmation |
| `openid email` | afficher le compte connecté |

## 3. Créer l'identifiant

1. **API et services → Identifiants → Créer des identifiants → ID client OAuth**.
2. Type d'application : **Application de bureau**. L'adresse de retour `http://127.0.0.1:8080/…` est alors acceptée automatiquement.
3. Copie l'ID client et le code secret dans `.env` :

   ```
   GOOGLE_CLIENT_ID=…
   GOOGLE_CLIENT_SECRET=…
   ```

4. Vérifie que `HWEI_ENCRYPTION_KEY` est défini (le jeton Google est chiffré en base), puis redémarre le backend.

## 4. Se connecter

Dans l'appli : **Réglages → Google → Connecter mon compte Google**. Valide dans le navigateur, puis clique sur **Actualiser**.

Pour couper l'accès : **Déconnecter**. Le jeton est révoqué chez Google et supprimé de la base.

> **Changer la clé de chiffrement** : mets l'ancienne valeur dans `HWEI_ENCRYPTION_KEY_PREVIOUS` et la nouvelle dans `HWEI_ENCRYPTION_KEY`, redémarre une fois (le jeton est rechiffré au démarrage, message « Jeton Google rechiffré » dans le journal), puis vide `HWEI_ENCRYPTION_KEY_PREVIOUS`. Le chiffré est lié à sa colonne : recopié ailleurs en base, il ne se déchiffre plus.

> **Revenir à une version antérieure du backend** : une version d'avant le 30 novembre 2026 ne lit pas le format `v2` du jeton. Après un tel retour, clique de nouveau sur **Connecter mon compte Google** : le jeton est remplacé ([ADR 0009](adr/0009-format-v2-des-secrets-chiffres.md)).

> En mode test, Google expire le jeton au bout de 7 jours. Hwei le détecte, te prévient et il suffit de te reconnecter. Pour éviter cette expiration, il faut publier l'appli, ce qui demande une vérification de Google.
