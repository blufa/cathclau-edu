package gn.lacaeducation.expenses;

import java.math.BigDecimal;

/**
 * API publique du module expenses pour le reporting financier (§10.2, carte "Solde de caisse
 * cumulé") : cumul des dépenses d'un tenant, tous mois confondus.
 */
public interface SchoolExpenseStatsProvider {

    /** Cumul, depuis toujours, de toutes les lignes de dépense du tenant — tous mois/fiches
     * confondus, qu'elles soient déjà clôturées ou non (une dépense saisie est déjà sortie de la
     * caisse, peu importe le statut administratif de la fiche qui la contient). */
    BigDecimal cumulativeExpenses(Long tenantId);
}
