package gn.lacaeducation.students.application.event;

/** Published BEFORE an enrollment row is physically deleted (never on a simple status change — see
 * {@link EnrollmentCancelledEvent}/{@link EnrollmentAbandonedEvent} for those). Synchronous
 * ({@code @EventListener}, not {@code @Async}) so a listener can veto the deletion by throwing —
 * consumed by billing ({@code EnrollmentDeletionGuardListener}) to block it when the student already
 * has invoices tied to this academic year: a hard delete leaves them permanently orphaned (no
 * enrollment to attach to, never cleaned up by any other listener) — §retour fondateur, incident réel
 * en production : une inscription supprimée par erreur puis recréée a laissé un jeu de factures
 * fantômes (jamais payées), gonflant le facturé/impayé sans qu'aucun argent ne soit perdu. */
public record EnrollmentDeletionRequestedEvent(Long tenantId, Long studentId, Long classId, Long academicYearId) {}
