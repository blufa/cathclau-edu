package gn.lacaeducation.billing.application.service;

import gn.lacaeducation.billing.application.port.in.InvoiceUseCase;
import gn.lacaeducation.billing.domain.InvoiceStatus;
import gn.lacaeducation.common.BusinessRuleException;
import gn.lacaeducation.students.application.event.EnrollmentDeletionRequestedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bloque la suppression physique d'une inscription ({@link EnrollmentDeletionRequestedEvent}, publié
 * de façon SYNCHRONE par {@code InscriptionService#delete}) dès que l'élève a déjà des factures non
 * annulées pour l'année scolaire de cette inscription — une suppression physique ne prévient aucun
 * autre module, contrairement à une annulation de statut ({@code cancel}/{@code abandon}, déjà
 * écoutées par {@link EnrollmentAbandonedInvoiceListener}/{@code ClassTransferInvoiceListener}) :
 * sans ce garde-fou, les factures déjà générées restent orphelines indéfiniment, jamais nettoyées
 * (§retour fondateur, incident réel en production constaté sur un élève — jeu de factures fantômes
 * jamais payées, resté après une suppression par erreur puis une réinscription).
 */
@Component
@RequiredArgsConstructor
public class EnrollmentDeletionGuardListener {

    private final InvoiceUseCase invoiceUseCase;

    @EventListener
    @Transactional(readOnly = true)
    public void onEnrollmentDeletionRequested(EnrollmentDeletionRequestedEvent event) {
        boolean hasInvoices = invoiceUseCase.findByStudentId(event.studentId()).stream()
                .filter(i -> i.getStatus() != InvoiceStatus.CANCELLED)
                .anyMatch(i -> event.academicYearId() == null || event.academicYearId().equals(i.getAcademicYearId()));
        if (hasInvoices) {
            throw new BusinessRuleException(
                    "Cette inscription a déjà des factures associées — utilisez un transfert de classe, "
                            + "un abandon ou une annulation (qui nettoient déjà les factures) plutôt qu'une "
                            + "suppression directe, qui les laisserait orphelines.");
        }
    }
}
