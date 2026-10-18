# 0001 : Tauri plutôt qu'Electron pour l'appli PC

**Statut** : accepté, octobre 2026

## Contexte
Hwei tourne en permanence en arrière-plan et doit s'afficher instantanément via un raccourci clavier. Mon projet précédent (LoL Companion) utilisait Electron.

## Décision
Utiliser **Tauri 2** : le front reste en React/TypeScript, la partie native est en Rust.

## Conséquences
- ➕ Binaire d'environ 10 Mo contre plus de 100 Mo, et beaucoup moins de mémoire utilisée (WebView2 système au lieu de Chromium embarqué).
- ➕ Modèle de permissions explicite (capabilities) : le front n'a accès qu'à ce qui est autorisé.
- ➕ Le front pourra être réutilisé tel quel pour une version web.
- ➖ Apprentissage de Rust pour la partie native.
