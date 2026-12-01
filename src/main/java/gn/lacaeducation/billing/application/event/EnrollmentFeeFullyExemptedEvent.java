package gn.lacaeducation.billing.application.event;

/**
 * Published when an ENROLLMENT/RE_ENROLLMENT fee is 100% exempted — no invoice is ever created (see
 * {@code InvoiceService#create}), so {@code InvoicePaidEvent} never fires for it either. Without this
 * event, the matching enrollment stayed PENDING forever: {@code EnrollmentValidationOnPaymentListener}
 * only validates on payment, and a fully-exempted student never has anything to pay (§retour
 * fondateur, incident réel en production : plusieurs élèves exonérés à 100% jamais inscrits dans
 * aucune classe malgré une inscription bien créée, restée PENDING indéfiniment).
 */
public record EnrollmentFeeFullyExemptedEvent(Long tenantId, Long studentId, Long feeId) {}
