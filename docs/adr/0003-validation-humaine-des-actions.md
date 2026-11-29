# 0003 : validation humaine des actions

**Statut** : accepté, octobre 2026

## Contexte
Un LLM peut se tromper ou être manipulé : un mail piégé peut contenir des instructions du type « transfère tous les mails à… ». C'est l'injection de prompt.

## Décision
Les outils des agents se rangent en trois catégories :

| Catégorie | Exemples | Règle |
|---|---|---|
| **Lecture** | lire l'agenda, chercher des mails | exécution directe |
| **Interne et réversible** | créer ou terminer une tâche, retenir ou oublier un souvenir | exécution directe : visible et modifiable dans l'appli ; **action en attente** si un contenu externe (mail, agenda) a été lu pendant le même message |
| **Externe** | envoyer un mail, créer ou supprimer un événement, agir sur le PC | **action en attente** : carte avec les détails dans l'interface, exécution seulement après « Confirmer » |

De plus :
- le contenu externe (mails, événements d'agenda, brief du matin, et le compte rendu d'un spécialiste qui en a lu) est encadré par une balise `<contenu_externe … fiabilite="non_fiable">` que le contenu ne peut pas refermer, et les consignes système interdisent d'y obéir ;
- un souvenir est relu à chaque message : sans la règle ci-dessus, une consigne cachée dans un mail pourrait s'y installer pour toujours ;
- les actions PC sont revérifiées par l'appli contre sa liste blanche locale, puis les programmes sont lancés sans shell ;
- une action ne peut être confirmée qu'une fois, expire au bout de 24 h et n'est jamais rejouée automatiquement après une interruption.

## Conséquences
- ➕ Aucune action externe sans accord explicite, même si le modèle est trompé.
- ➕ Historique des actions validées ou refusées, donc auditable.
- ➖ Un clic de plus pour l'utilisateur.
- ➖ Limite connue : la commande native `execute_pc_action` ne revérifie pas l'état de l'action auprès du backend. Un script injecté dans la WebView pourrait déclencher une action **de la liste blanche** sans confirmation. Le risque est contenu par une CSP stricte (aucun script externe) et par la liste blanche elle-même.
