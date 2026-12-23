-- I concetti estratti finora avevano relazioni poco precise: si ricomincia lo studio con il nuovo metodo.
-- PDF, domande, risposte e mappe salvate restano.
DELETE FROM concept;
UPDATE chunk SET learned_at = NULL, learn_attempts = 0;
