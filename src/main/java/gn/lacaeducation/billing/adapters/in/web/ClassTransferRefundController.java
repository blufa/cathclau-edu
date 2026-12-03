package gn.lacaeducation.billing.adapters.in.web;

import gn.lacaeducation.billing.application.port.in.ClassTransferRefundUseCase;
import gn.lacaeducation.billing.domain.ClassTransferRefund;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Surplus de crédit laissés par un transfert de classe (§retour comptable) — le parent avait déjà
 * réglé plus que ce que coûtent les mensualités de la nouvelle classe. Visible sur le reçu
 * (§OpenPdfReceiptGenerator) tant qu'il n'est pas marqué remboursé ici.
 */
@Tag(name = "Class transfer refunds", description = "Surplus à rembourser après un transfert de classe")
@RestController
@RequestMapping("/api/v1/billing/class-transfer-refunds")
@RequiredArgsConstructor
public class ClassTransferRefundController {

    private final ClassTransferRefundUseCase useCase;

    @Operation(summary = "Historique des surplus (remboursés ou non) d'un élève")
    @PreAuthorize("hasAuthority('facture:read')")
    @GetMapping("/student/{studentId}")
    public List<ClassTransferRefund> findByStudent(@PathVariable Long studentId) {
        return useCase.findByStudentId(studentId);
    }

    @Operation(summary = "Tous les surplus en attente de remboursement (tout élève confondu), noms déjà résolus")
    @PreAuthorize("hasAuthority('facture:read')")
    @GetMapping("/en-attente")
    public List<ClassTransferRefundUseCase.PendingRefund> findAllPending() {
        return useCase.findAllPending();
    }

    @Operation(summary = "Confirmer que le surplus a été physiquement remboursé au parent")
    @PreAuthorize("hasAuthority('facture:update')")
    @PatchMapping("/{id}/rembourse")
    public ClassTransferRefund markRefunded(@PathVariable Long id) {
        return useCase.markRefunded(id);
    }

    @Operation(summary = "Retenter le report en crédit de ce surplus sur les factures encore dues de "
            + "l'élève (régularisation après correctif) — ne touche jamais un surplus réel, seulement "
            + "les cas où une facture peut maintenant l'absorber")
    @PreAuthorize("hasAuthority('facture:update')")
    @PostMapping("/{id}/reessayer")
    public ClassTransferRefundUseCase.RetryResult retryCredit(@PathVariable Long id) {
        return useCase.retryCredit(id);
    }

    @Operation(summary = "Retenter le report en crédit de TOUS les surplus en attente (régularisation "
            + "en masse après correctif)")
    @PreAuthorize("hasAuthority('facture:update')")
    @PostMapping("/reessayer-tout")
    public List<ClassTransferRefundUseCase.RetryResult> retryAllPending() {
        return useCase.retryAllPending();
    }
}
