# Hwei sur iPhone

L'appli iPhone se branche sur le **même serveur** que l'appli PC : mêmes conversations, mêmes tâches, mêmes actions à confirmer. Une action PC confirmée depuis l'iPhone (« ouvre mon projet ») est exécutée par l'appli PC dès qu'elle est allumée.

## 1. Rendre le serveur accessible avec Tailscale

Le serveur n'écoute que sur ton PC (`127.0.0.1`). Tailscale crée un réseau privé chiffré entre tes appareils, et `tailscale serve` lui donne une adresse **HTTPS** valide sans ouvrir aucun port.

1. Installe [Tailscale](https://tailscale.com/download) sur le PC et sur l'iPhone, avec le même compte.
2. Dans la console d'administration de Tailscale, active **MagicDNS** et **HTTPS Certificates** (onglet DNS).
3. Sur le PC, avec le backend lancé :

   ```bash
   tailscale serve --bg 8080
   ```

   La commande affiche une adresse du type `https://mon-pc.tailnet-1234.ts.net`. Le trafic arrive sur le PC par `127.0.0.1` : la sécurité du serveur ne change pas, et le jeton d'API reste obligatoire.

## 2. Installer l'appli avec SideStore

L'IPA est construite par GitHub Actions, sans Mac :

1. Sur GitHub : **Actions → iOS → dernier run réussi → Artifacts → Hwei-ipa**. Télécharge et décompresse : tu obtiens `Hwei.ipa`.
2. Transfère `Hwei.ipa` sur l'iPhone (AirDrop, Fichiers, iCloud Drive).
3. Dans **SideStore → My Apps → +**, choisis `Hwei.ipa`. SideStore la signe avec ton identifiant Apple.
4. Comme pour toute appli SideStore, pense à la réactiver tous les 7 jours (SideStore le fait en arrière-plan si le VPN de SideStore est actif).

> Pour recompiler à la demande : **Actions → iOS → Run workflow**.

## 3. Configurer

Dans **Réglages** de l'appli :
- **Adresse** : l'URL `https://…ts.net` affichée par `tailscale serve` ;
- **Jeton** : la valeur de `HWEI_API_TOKEN` (fichier `.env` du serveur). Il est rangé dans le trousseau de l'iPhone.

## 4. Siri et le bouton Action

L'appli déclare deux raccourcis, disponibles dans l'app **Raccourcis** :

| Raccourci | Ce qu'il fait |
|---|---|
| **Demander à Hwei** | « Dis Siri, demande à Hwei » : Siri te demande ta question et lit la réponse, sans ouvrir l'appli |
| **Parler à Hwei** | ouvre Hwei directement en dictée : idéal pour le **bouton Action** (Réglages → Bouton Action → Raccourci → Parler à Hwei) |

La dictée utilise la reconnaissance vocale d'Apple, **sur l'iPhone** quand le français est disponible hors ligne.

## Limites dues au compte Apple gratuit

| Fonction | État |
|---|---|
| Rappels des tâches | ✅ notifications **locales**, programmées par l'iPhone à chaque synchronisation |
| Notifications envoyées par le serveur (push) | ❌ réservées aux comptes développeur payants |
| Réactivation | tous les 7 jours via SideStore |
