package gn.lacaeducation.billing.application.port.in;

import gn.lacaeducation.billing.domain.ClassTransferRefund;

import java.math.BigDecimal;
import java.util.List;

public interface ClassTransferRefundUseCase {
    ClassTransferRefund record(Long tenantId, Long studentId, Long oldClassId, Long newClassId,
                               BigDecimal amount, String reason);
    /** Tous les surplus de CET élève, remboursés ou non (le plus récent en premier). */
    List<ClassTransferRefund> findByStudentId(Long studentId);
    /** Uniquement ceux pas encore remboursés — c'est cette liste qui doit apparaître sur un reçu. */
    List<ClassTransferRefund> findPendingByStudentId(Long studentId);
    ClassTransferRefund markRefunded(Long id);

    /** Surplus en attente, tenant courant, noms déjà résolus (élève/classes) — pour un écran de
     * régularisation (§retour comptable : "ajouter un écran pour voir/régulariser ces surplus"), aucun
     * identifiant brut à afficher. */
    record PendingRefund(Long id, Long studentId, String studentName, String studentNumber,
                         String oldClassName, String newClassName, BigDecimal amount, String reason,
                         java.time.LocalDateTime createdAt) {}

    List<PendingRefund> findAllPending();

    /**
     * Retente le report en crédit d'un surplus en attente (§retour fondateur : plusieurs
     * "remboursements" fantômes causés par un bug d'idempotence maintenant corrigé —
     * {@code ClassTransferInvoiceListener}/{@code InvoiceService#generateMonthly} refusaient de
     * régénérer une facture déjà existante, même ANNULÉE, bloquant silencieusement toute
     * réapplication). Ne touche JAMAIS un surplus dont l'élève n'est plus, actuellement, dans la
     * classe {@code newClassId} du transfert (trop risqué de deviner plus loin) ; applique le crédit
     * sur les factures MONTHLY/ENROLLMENT/RE_ENROLLMENT encore dues de cet élève, dans la limite du
     * solde de chacune — jamais plus. Un surplus entièrement réabsorbé est supprimé (jamais marqué
     * "remboursé", aucun argent n'a été rendu) ; un surplus réel (prix réellement différent, aucune
     * facture à réabsorber) reste intact, inchangé.
     */
    record RetryResult(Long refundId, Long studentId, java.math.BigDecimal appliedAmount,
                       java.math.BigDecimal remainingAmount, String outcome) {}

    RetryResult retryCredit(Long id);

    /** Repasse {@link #retryCredit} sur tous les surplus en attente du tenant courant — pour
     * régulariser en masse après ce correctif, plutôt qu'un par un. */
    List<RetryResult> retryAllPending();
}
