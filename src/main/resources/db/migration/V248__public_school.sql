-- Réglage par établissement (SUPER_ADMIN uniquement) : école publique, sans scolarité payante —
-- seulement inscription/réinscription. Simplifie le tableau de bord (plus de cartes "Encaissé",
-- "Solde de caisse", "État financier"...) et l'écran d'inscription (plus d'exonération/paiement
-- mensuel, sans objet pour ce type d'école). Désactivé par défaut.
ALTER TABLE tenant ADD COLUMN public_school BOOLEAN NOT NULL DEFAULT FALSE;
