-- Réglage par établissement (SUPER_ADMIN uniquement) : une seule note par interrogation, jamais de
-- case Orale/Écrite — pour les écoles (ex. collège public) où une interrogation ne comporte qu'une
-- seule note écrite. Comportement actuel (Orale/Écrite) inchangé par défaut pour toutes les écoles.
ALTER TABLE tenant ADD COLUMN single_grade_entry BOOLEAN NOT NULL DEFAULT FALSE;
