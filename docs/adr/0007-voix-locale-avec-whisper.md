# 0007 : voix locale avec Whisper, mot d'activation détecté dans la transcription

**Statut** : accepté, octobre 2026

## Contexte
La V2 ajoute la voix : « Hey Hwei » pour réveiller l'assistant, ou un raccourci à maintenir. Les solutions de mot d'activation dédiées (Picovoice Porcupine) demandent un compte et l'entraînement du mot sur leur plateforme. La reconnaissance par API cloud enverrait la voix sur Internet en permanence.

## Décision
- **Transcription locale** avec whisper.cpp (`whisper-rs`) et un modèle quantifié de 60 Mo, téléchargé à la demande et vérifié par SHA-256.
- **Détection de voix par énergie** (bruit de fond adaptatif) : Whisper n'est appelé que sur des segments où quelqu'un parle.
- **Mot d'activation détecté dans le texte transcrit** : une salutation (« hey », « hé »…) suivie d'un mot qui a la forme sonore de « Hwei » (h? + w/ou/u + voyelles). « Oui » est exclu.
- **Encodeur limité à la durée réelle** (`audio_ctx`) et jeu d'instructions x86-64-v3 explicite.
- Synthèse vocale par les voix Windows (API Web Speech de la WebView), avec le micro coupé pendant la lecture.

## Mesures (modèle base q5_1, i7-14700KF, enregistrements de synthèse)
| Étape | Résultat |
|---|---|
| Conversation ordinaire | ignorée |
| « Hey Hwei » prononcé à l'anglaise | écoute ouverte en 0,55 s |
| Commande | transcrite mot pour mot en 0,65 s |
| Sans `audio_ctx` ni AVX2 | 3,8 s par commande, donc inutilisable |

## Conséquences
- ➕ Aucun son ne quitte le PC, pas de compte tiers, gratuit.
- ➕ Faible consommation au repos : seule la détection de voix tourne en continu.
- ➖ « Hwei » prononcé à la française (« ouè ») est souvent transcrit « oui », donc refusé. Il faut le prononcer « hé ouéï », ou utiliser le raccourci.
- ➖ Latence d'environ 0,5 s par segment de parole, plus élevée qu'un détecteur dédié.
- 🔁 L'interface `Transcriber` permet de changer de moteur sans toucher à la machine à états.
