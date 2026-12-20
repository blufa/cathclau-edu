-- Titre de la personne qui signe les documents pédagogiques (bulletins, fiches de résultat...) —
-- "Principal" par défaut (comportement actuel inchangé), mais une école peut appeler ce poste
-- "Censeur" ou tout autre titre : on ne peut pas être les deux à la fois, un seul titre configurable.
ALTER TABLE tenant ADD COLUMN director_title VARCHAR(60);
