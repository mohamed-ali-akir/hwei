# 0002 : backend séparé en Spring Boot

**Statut** : accepté, octobre 2026

## Contexte
Les agents IA, la mémoire et la proactivité pourraient vivre dans l'appli PC. Mais une appli iPhone est prévue après la V1 et devra partager les mêmes données et les mêmes agents.

## Décision
Un **backend Spring Boot (Java 25)** expose une API REST et porte toute la logique IA. Les clients (PC, puis iPhone) restent légers.

## Conséquences
- ➕ Un seul endroit pour la logique, la mémoire et les clés API, qui ne sont jamais embarquées dans un client.
- ➕ Le planificateur tourne même quand l'appli PC est fermée.
- ➕ L'écosystème Spring (sécurité, données, planification, supervision) couvre tous les besoins transverses.
- ➖ Un service de plus à lancer et à déployer.
