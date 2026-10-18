# 0004 : mémoire par recherche plein texte plutôt que par embeddings

**Statut** : accepté, octobre 2026

## Contexte
Hwei doit retrouver les faits pertinents (« mon tuteur s'appelle M. Durand ») pour enrichir le contexte du chef. L'approche classique, c'est le RAG par embeddings avec pgvector. Mais l'API Claude ne fournit pas d'embeddings : il faudrait un second fournisseur payant, ou un modèle local à installer.

## Décision
Utiliser la **recherche plein texte de PostgreSQL** avec la configuration `french` : colonne `tsvector` générée, index GIN, classement `ts_rank`. Le message de l'utilisateur est transformé en requête « mot1 | mot2 | … », en ne gardant que lettres et chiffres.

## Conséquences
- ➕ Aucun service ni coût supplémentaire ; résultat déterministe et testable.
- ➕ Racinisation française : « révisions » retrouve « réviser ».
- ➕ Le volume reste petit (2 000 faits au maximum), donc la recherche est instantanée.
- ➖ Pas de recherche par le sens : « mon encadrant » ne retrouvera pas « tuteur ». Le chef peut compenser en appelant `recall` avec d'autres mots.
- 🔁 Réversible : l'interface `MemoryContext` permet de brancher plus tard une recherche vectorielle sans toucher au chef.
