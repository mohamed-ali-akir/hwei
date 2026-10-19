# 0008 : IA locale gratuite (Ollama) et routeur d'intentions

**Statut** : accepté, octobre 2026. Inspiré des choix du projet Jarvis de sosoj92 : routage avant le LLM, petit modèle local, outils réduits.

## Contexte
L'API Claude est payante, et l'utilisateur veut un assistant gratuit. Un modèle local (Ollama, RTX 3070 avec 8 Go) est gratuit, mais il **consomme la carte graphique**, et un petit modèle se trompe plus souvent.

## Décision
1. **Ollama par défaut** (`HWEI_AI_PROVIDER=ollama`), avec `qwen3.5:4b` (3,3 Go de VRAM). Claude reste disponible en option.
2. **Routeur d'intentions avant l'IA** : rappels, ajout, liste et fin de tâche, heure, « retiens que… » et ouverture de projet sont traités par des règles. Au moindre doute (demande composée, plusieurs tâches possibles, moment flou), la demande passe à l'IA.
3. **Mode direct** pour les modèles locaux : un seul agent avec les outils, au lieu d'un chef qui délègue. C'est deux fois moins d'appels, avec un prompt système stable qu'Ollama garde en cache. La délégation reste le mode utilisé avec Claude (`HWEI_AI_DELEGATION=auto|on|off`).
4. **Outils réduits** : agenda et mails ne sont pas proposés tant que Google n'est pas connecté.
5. **Le modèle recopie, le serveur calcule** : les moments sont donnés avec les mots de l'utilisateur (« demain matin vers 9h30 ») et interprétés par `FrenchTime`. Une tâche datée a un seul champ `when`, qui sert à la fois d'échéance et de rappel.
6. **Modèle déchargé de la carte graphique après 2 minutes** d'inactivité, et **nouvel essai** si le modèle écrit un appel d'outil en texte.

## Mesures (RTX 3070, programmes de fond actifs)
| Étape | Avant | Après |
|---|---|---|
| Rappel « dans 10 minutes » | ~25 s, heure fausse (10 h 30 au lieu de 10 h 03) | **0,1 s** par les règles, heure juste |
| « Préviens-moi vers 20 h » | rappel à 3 h 48 (calcul faux du modèle) | 0,1 s, 20 h |
| « Médicaments dans un quart d'heure » | échéance sans rappel, donc pas de notification | 0,1 s, rappel juste |
| Question générale | — | 0,7 à 1,8 s |
| VRAM du modèle | 6,2 Go, gardés 30 min | 3,3 Go, libérés après 2 min |

## Conséquences
- ➕ Gratuit, privé, et la plupart des commandes du quotidien ne touchent plus la carte graphique.
- ➕ Les erreurs de date d'un petit modèle sont évitées par construction.
- ➖ Un modèle de 4B reste moins fiable que Claude sur les demandes complexes. Il invente parfois une phrase en trop.
- ➖ Les règles ne couvrent que des tournures connues : les autres passent à l'IA, plus lente.
- 🔁 Tout est réglable dans `.env` (modèle, délégation, délai de déchargement, fournisseur).
