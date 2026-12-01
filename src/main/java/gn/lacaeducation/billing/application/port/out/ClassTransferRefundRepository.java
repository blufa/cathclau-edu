package gn.lacaeducation.billing.application.port.out;

import gn.lacaeducation.billing.domain.ClassTransferRefund;

import java.util.List;
import java.util.Optional;

public interface ClassTransferRefundRepository {
    ClassTransferRefund save(ClassTransferRefund refund);
    Optional<ClassTransferRefund> findById(Long id);
    List<ClassTransferRefund> findByStudentId(Long studentId);
    /** Tenant du contexte courant (filtre Hibernate déjà actif) — le plus ancien d'abord (§retour
     * comptable : régulariser les surplus en attente depuis le plus longtemps). */
    List<ClassTransferRefund> findPending();
    /** Un surplus entièrement réabsorbé en crédit (voir {@code ClassTransferRefundUseCase#retryCredit})
     * n'est plus un remboursement à faire — supprimé, jamais marqué "remboursé" (aucun argent n'a
     * physiquement été rendu). */
    void deleteById(Long id);
}
