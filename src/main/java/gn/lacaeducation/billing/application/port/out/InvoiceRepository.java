package gn.lacaeducation.billing.application.port.out;
import gn.lacaeducation.billing.domain.Invoice;
import gn.lacaeducation.billing.domain.InvoiceStatus;
import java.util.List;
import java.util.Optional;
public interface InvoiceRepository {
    Invoice save(Invoice invoice);
    Optional<Invoice> findById(Long id);
    Optional<Invoice> findByReference(String reference);
    List<Invoice> findByStudentId(Long studentId);
    List<Invoice> findByTenantId(Long tenantId);
    List<Invoice> findByTenantIdAndStatus(Long tenantId, InvoiceStatus status);
    List<Invoice> findByTenantIdAndAcademicYearId(Long tenantId, Long academicYearId);
    List<Invoice> findByFeeId(Long feeId);
    List<Invoice> findByInstallmentId(Long installmentId);
    boolean existsByStudentIdAndFeeId(Long studentId, Long feeId);
    boolean existsByStudentIdAndInstallmentId(Long studentId, Long installmentId);
    /** Idempotence pour une facture éclatée mois par mois (opt-in paiement mensuel, §billing) : une
     * même échéance multi-mois produit alors plusieurs factures pour le même élève, distinguées par
     * leur periodLabel (un mois précis) plutôt que par le seul installmentId. */
    boolean existsByStudentIdAndInstallmentIdAndPeriodLabel(Long studentId, Long installmentId, String periodLabel);
    /** Mêmes idempotences que ci-dessus, mais EXCLUANT les factures déjà ANNULÉES (§retour comptable
     * réel : un élève qui retransfère vers une classe/section où il avait déjà été facturé — ex. un
     * aller-retour A→B→A entre deux sections — se retrouvait avec ce crédit jamais réappliqué, compté
     * à tort comme un "remboursement" : la facture ANNULÉE de son passage précédent dans cette classe
     * bloquait silencieusement la régénération, {@link #existsByStudentIdAndFeeId}/
     * {@link #existsByStudentIdAndInstallmentId}/{@link #existsByStudentIdAndInstallmentIdAndPeriodLabel}
     * ne faisant aucune différence de statut). À utiliser partout où l'idempotence sert à éviter un
     * DOUBLON ACTIF, jamais à bloquer une régénération légitime après annulation. */
    boolean existsByStudentIdAndFeeIdAndStatusNot(Long studentId, Long feeId, InvoiceStatus status);
    boolean existsByStudentIdAndInstallmentIdAndStatusNot(Long studentId, Long installmentId, InvoiceStatus status);
    boolean existsByStudentIdAndInstallmentIdAndPeriodLabelAndStatusNot(
            Long studentId, Long installmentId, String periodLabel, InvoiceStatus status);
    void deleteById(Long id);
    boolean existsById(Long id);
}
