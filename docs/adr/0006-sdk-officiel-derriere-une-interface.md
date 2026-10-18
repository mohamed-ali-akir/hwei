# 0006 : SDK officiel d'Anthropic derrière une interface

**Statut** : accepté, octobre 2026

## Contexte
Il fallait choisir entre Spring AI (abstraction multi-fournisseurs) et le SDK Java officiel `anthropic-java`. Pour le multi-agents, deux points sont critiques :
- renvoyer **intacte** la réponse de l'assistant (blocs de réflexion compris) pendant une boucle d'outils ;
- maîtriser le cache de prompt, l'effort et le traitement des refus.

## Décision
- Utiliser le **SDK officiel**, qui suit l'API au plus près.
- Isoler tout le code lié à l'API dans `AnthropicAgentRunner`, derrière l'interface `AgentRunner`.
- Ne faire dépendre les agents et les outils que de types propres à Hwei (`AgentTool`, `ToolInput`, `Specialist`).

## Conséquences
- ➕ Les nouveautés de l'API sont disponibles sans attendre une couche intermédiaire.
- ➕ Les domaines ne connaissent pas le SDK : changer de fournisseur ne toucherait qu'une classe.
- ➕ Tests réalistes contre un faux serveur HTTP : la vraie sérialisation du SDK est exercée.
- ➖ La boucle d'outils est écrite à la main (environ 150 lignes), mais elle est testée.
