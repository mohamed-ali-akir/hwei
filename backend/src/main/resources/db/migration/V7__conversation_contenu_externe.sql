-- Une conversation dont une réponse a été rédigée après la lecture d'un mail ou d'un agenda reste marquée :
-- la réponse peut recopier une consigne piégée, qui revient au modèle dans l'historique des messages suivants.

-- Les conversations déjà enregistrées ont pu lire un contenu externe sans que rien ne le note : par prudence,
-- elles démarrent marquées (une écriture de l'IA y demandera une confirmation). Les nouvelles, non.
ALTER TABLE conversation ADD COLUMN external_content_read BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE conversation ALTER COLUMN external_content_read SET DEFAULT FALSE;
