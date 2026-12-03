package gn.lacaeducation.billing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * API publique du module billing pour le reporting financier de l'école (§10.2) : agrégats de
 * facturation d'un tenant (facturé, encaissé, impayés, taux de recouvrement).
 */
public interface SchoolBillingStatsProvider {

    /**
     * @param invoiced      total facturé (somme des montants totaux)
     * @param collected     total encaissé (somme des montants payés)
     * @param outstanding   reste dû (somme des soldes restants)
     * @param recoveryRate  taux de recouvrement (encaissé / facturé, en %)
     * @param unpaidCount   nombre de factures impayées ou partielles
     * @param paidCount     nombre de factures intégralement encaissées (statut PAYEE)
     */
    record BillingStats(BigDecimal invoiced, BigDecimal collected, BigDecimal outstanding,
                        BigDecimal recoveryRate, long unpaidCount, long paidCount) {}

    BillingStats billingStats(Long tenantId);

    // ── Vision Fondateur (features/14) : recouvrement détaillé par année scolaire ──

    record ClassRecovery(Long classId, BigDecimal invoiced, BigDecimal collected,
                         BigDecimal outstanding, BigDecimal recoveryRate) {}

    record PeriodRecovery(String periodLabel, BigDecimal invoiced, BigDecimal collected,
                          BigDecimal outstanding, BigDecimal recoveryRate) {}

    record TopDebtor(Long studentId, Long classId, BigDecimal outstanding) {}

    record RecoveryBreakdown(BillingStats overall, List<ClassRecovery> byClass,
                             List<PeriodRecovery> byPeriod, List<TopDebtor> topDebtors) {}

    /** Recouvrement d'une année scolaire donnée, ventilé par classe et par période/mensualité. */
    RecoveryBreakdown recoveryBreakdown(Long tenantId, Long academicYearId, int topDebtorLimit);

    /**
     * @param activeExemptionsCount  nombre d'exonérations actives (toutes catégories)
     * @param totalExemptions        exonérations totales (100 %) actives
     * @param partialExemptions      exonérations partielles actives
     * @param exemptionDiscountAmount   montant réellement déduit des factures via une exonération ou un
     *                                  avantage personnel (§billing, accordé par le comptable à
     *                                  l'inscription — seul mécanisme de remise manuel effectivement
     *                                  utilisé aujourd'hui ; la détection automatique par fratrie a été
     *                                  retirée du calcul, voir InvoiceService#computeApplicableDiscount)
     * @param exemptionDiscountInvoiceCount      nombre de factures (hors annulées) portant une telle remise
     * @param exemptionDiscountInvoicePaidCount  parmi celles-ci, nombre déjà encaissées (statut PAYEE)
     * @param studentsFullySettledMonthlyFees  élèves dont toutes les factures MENSUALITE de l'année sont PAYEE
     * @param earlyPaymentDiscountApplied      montant réellement déduit des factures via la remise
     *                                         "paiement anticipé" (§billing, EarlyPaymentDiscountRule) —
     *                                         remise réelle, pas une estimation.
     * @param totalExemptionEstimatedValue     ESTIMATION (§retour fondateurs) de la valeur des
     *                                         exonérations TOTALES (100 %) actives sur la mensualité —
     *                                         somme des échéances configurées pour la classe de chaque
     *                                         élève concerné. Distincte de {@code exemptionDiscountAmount}
     *                                         à dessein : une exonération 100% ne produit JAMAIS de
     *                                         facture (voir InvoiceService#buildAndSaveInvoice, pour
     *                                         éviter qu'une facture à 0 GNF soit cochée par erreur avec
     *                                         le reste) — ce montant n'existe donc nulle part en base,
     *                                         recalculé à la volée à chaque consultation, jamais aussi
     *                                         précis qu'un vrai montant facturé (ex. ne reflète pas une
     *                                         exonération accordée/révoquée en cours d'année).
     */
    record SubsidyStats(long activeExemptionsCount, long totalExemptions, long partialExemptions,
                        BigDecimal exemptionDiscountAmount, long exemptionDiscountInvoiceCount,
                        long exemptionDiscountInvoicePaidCount, int studentsFullySettledMonthlyFees,
                        BigDecimal earlyPaymentDiscountApplied, BigDecimal totalExemptionEstimatedValue) {}

    SubsidyStats subsidyStats(Long tenantId, Long academicYearId);

    /** Une échéance de frais (installment) à venir, triée par date limite croissante. */
    record UpcomingInstallment(Long installmentId, Long feeId, String label, LocalDate dueDate, BigDecimal amount) {}

    /** Prochaines échéances de paiement du tenant (statut PENDING) dans les {@code daysAhead}
     * prochains jours, limitées à {@code limit} résultats — pour le dashboard école. */
    List<UpcomingInstallment> upcomingInstallments(Long tenantId, int daysAhead, int limit);

    /** Montant total « annulé » (écrit à zéro, jamais remboursé) par élève sur une année scolaire —
     * somme de (totalAmount − paidAmount) de ses factures CANCELLED de cette année. Sert à la Vision
     * Fondateur (§14) à justifier la disparition d'anciennes factures impayées des statistiques de
     * recouvrement (ex. élève abandonné, voir EnrollmentAbandonedInvoiceListener) — ce qui a déjà été
     * encaissé n'entre jamais dans ce montant. */
    Map<Long, BigDecimal> writtenOffAmountByStudent(Long tenantId, Long academicYearId, List<Long> studentIds);

    /** Montant RÉELLEMENT encaissé (jamais une retenue "avantage personnel" sur salaire, voir
     * {@code gn.lacaeducation.payments.domain.PaymentChannel#PAYROLL_DEDUCTION}) sur les factures
     * d'inscription/réinscription (§retour fondateur : "Recettes d'inscription · Encaissées" comptait
     * encore ce règlement non-cash comme de l'argent reçu — même biais déjà corrigé sur l'État
     * financier et les écrans de recouvrement, trouvé sur un troisième écran). {@code paidAmount −
     * creditedAmount − montant réglé par retenue salariale}, jamais le total brut facturé. */
    BigDecimal enrollmentReceipts(Long tenantId);
}
