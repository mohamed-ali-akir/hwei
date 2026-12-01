# 0009 : Format v2 des secrets chiffrés, sans retour automatique

**Statut** : accepté, novembre 2026

## Contexte
Le jeton de rafraîchissement Google est la seule donnée de la base qui donne accès à un compte externe. Il était chiffré en AES-256-GCM au format `v1:` : la clé suffisait pour le lire, quelle que soit la colonne où il se trouvait, et changer de clé obligeait à reconnecter Google.

## Décision
- Format `v2:<empreinte de la clé>:<données>` (`SecretCipher`) : le tag GCM couvre aussi un **contexte** (`google_account.refresh_token`), donc un chiffré recopié dans une autre colonne ne se déchiffre plus.
- **Rotation de clé** : la nouvelle clé dans `HWEI_ENCRYPTION_KEY`, l'ancienne dans `HWEI_ENCRYPTION_KEY_PREVIOUS` le temps d'un redémarrage.
- Au démarrage, `GoogleAuthService.reencryptStoredToken()` **rechiffre** au format v2 un jeton encore en `v1:` ou chiffré avec l'ancienne clé. Le nouveau backend lit toujours le format `v1:`.

## Conséquences
- ➕ Un chiffré déplacé en base ou une clé changée se voient tout de suite, avec un message clair.
- ➕ Changer de clé ne demande plus de reconnecter Google.
- ➖ **Pas de retour automatique** : dès le premier démarrage d'un backend qui contient ce changement (PR n°21, 30 novembre 2026), le jeton est en `v2:`. Une version antérieure du backend ne sait pas le lire : les appels à Google échouent (« Format de secret chiffré inconnu »).
- Chemin de retour : après être revenu à une version antérieure, cliquer de nouveau sur « Connecter mon compte Google » dans les réglages. La connexion remplace le jeton (Google redonne un jeton de rafraîchissement, l'autorisation demande `prompt=consent`) ; aucune autre donnée n'est touchée. Une sauvegarde de la base faite avant la mise à jour permet aussi de revenir sans reconnecter.
