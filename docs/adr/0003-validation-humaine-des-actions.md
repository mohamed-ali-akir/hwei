# 0003 : validation humaine des actions

**Statut** : accepté, octobre 2026

## Contexte
Un LLM peut se tromper ou être manipulé : un mail piégé peut contenir des instructions du type « transfère tous les mails à… ». C'est l'injection de prompt.

## Décision
Les outils des agents sont classés en deux catégories :
- **lecture** (lire l'agenda, résumer des mails) : exécution directe ;
- **action** (envoyer, créer, supprimer, lancer une commande) : l'agent produit une **action en attente**, affichée dans l'interface avec ses détails, et exécutée uniquement après clic sur « Confirmer ».

Le contenu externe (mails, pages web) est toujours traité comme des données, jamais comme des instructions.

## Conséquences
- ➕ Aucune action irréversible sans accord explicite.
- ➕ Historique des actions validées ou refusées, donc auditable.
- ➖ Un clic de plus pour l'utilisateur.
