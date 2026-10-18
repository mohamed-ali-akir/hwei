# 0005 : PostgreSQL embarqué pour les tests et le développement local

**Statut** : accepté, octobre 2026

## Contexte
Les tests d'intégration doivent tourner sur le vrai moteur de production (recherche plein texte `french`, `TIMESTAMPTZ`, colonnes générées) : H2 ne le permet pas. Testcontainers est le choix habituel, mais il exige Docker, absent du poste de développement.

## Décision
Utiliser `io.zonky.test:embedded-postgres`, qui lance de vrais binaires PostgreSQL depuis la JVM, sous Windows comme en CI Linux. Une seule instance est partagée par toute la suite de tests. Le même mécanisme sert à lancer Hwei en local sans Docker (`LocalHweiApplication`, données persistantes).

## Conséquences
- ➕ Tests fidèles à la production, sans Docker, en quelques secondes.
- ➕ Développement local possible sur n'importe quel PC avec un simple JDK.
- ➖ La base est partagée entre classes de test : chaque test nettoie les tables qu'il utilise.
- 🔁 Passer à Testcontainers ne demande de changer qu'une classe (`EmbeddedDatabaseInitializer`).
