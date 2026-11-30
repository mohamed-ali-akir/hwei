# 0003 : validation humaine des actions

**Statut** : accepté, octobre 2026

## Contexte
Un LLM peut se tromper ou être manipulé : un mail piégé peut contenir des instructions du type « transfère tous les mails à… ». C'est l'injection de prompt.

## Décision
Les outils des agents se rangent en trois catégories :

| Catégorie | Exemples | Règle |
|---|---|---|
| **Lecture** | lire l'agenda, chercher des mails | exécution directe |
| **Interne et réversible** | créer ou terminer une tâche, retenir ou oublier un souvenir | exécution directe : visible et modifiable dans l'appli ; **action en attente** si un contenu externe (mail, agenda) a été lu pendant ce message ou un message précédent de la conversation (une réponse peut recopier une consigne piégée, qui revient dans l'historique) |
| **Externe** | envoyer un mail, créer ou supprimer un événement, agir sur le PC | **action en attente** : carte avec les détails dans l'interface, exécution seulement après « Confirmer » (et, pour le PC, « OK » dans une fenêtre native) |

De plus :
- le contenu externe (mails, événements d'agenda, brief du matin, et le compte rendu d'un spécialiste qui en a lu) est encadré par une balise `<contenu_externe … fiabilite="non_fiable">` que le contenu ne peut pas refermer, et les consignes système interdisent d'y obéir ;
- un souvenir est relu à chaque message : sans la règle ci-dessus, une consigne cachée dans un mail pourrait s'y installer pour toujours ;
- les actions PC sont revérifiées par l'appli contre sa liste blanche locale, puis les programmes sont lancés sans shell ;
- une action ne peut être confirmée qu'une fois, expire au bout de 24 h et n'est jamais rejouée automatiquement après une interruption.

## Conséquences
- ➕ Aucune action externe sans accord explicite, même si le modèle est trompé.
- ➕ Historique des actions validées ou refusées, donc auditable.
- ➖ Un clic de plus pour l'utilisateur.
- ➕ La commande native `execute_pc_action` ne reçoit que l'identifiant de l'action : elle la relit chez le backend avec le jeton gardé côté Rust, n'accepte qu'une action exécutée par le PC au statut « confirmée », prend le type et le contenu dans la réponse du backend, et ne lance jamais deux fois la même action.
- ➕ Le jeton d'API n'est jamais rendu au JavaScript : l'interface appelle l'API par les commandes natives `api_request` et `api_stream`, qui n'acceptent que les chemins `/api/v1/` et `/actuator/`, visent l'adresse des réglages (sur ce PC seulement) et joignent le jeton tiré du coffre. L'écran des réglages sait seulement si un jeton est enregistré (`has_api_token`).
- ➕ Une action PC est confirmée une seconde fois dans une **fenêtre native** du système, ouverte par la partie Rust juste avant le lancement : elle affiche ce qui va réellement tourner (éditeur et dossier, programme et arguments, adresse), tiré des réglages de ce PC. Un script injecté dans la WebView peut encore confirmer une carte par `api_request`, mais il ne peut ni ouvrir ni valider cette fenêtre, que seule la partie Rust sait créer : rien ne se lance sans un clic de l'utilisateur sur « OK ».
- ➖ Limite connue : un tel script peut toujours confirmer une action exécutée par le serveur (mail, agenda). Le risque est contenu par une CSP stricte : aucun script externe, et la fenêtre ne joint aucun serveur (seulement l'IPC de Tauri).
