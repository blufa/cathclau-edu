package gn.lacaeducation.students.application.service;

import gn.lacaeducation.common.BusinessRuleException;
import gn.lacaeducation.common.ClassCapacityExceededException;
import gn.lacaeducation.common.ConflictException;
import gn.lacaeducation.common.ResourceNotFoundException;
import gn.lacaeducation.students.ArrearsPort;
import gn.lacaeducation.students.EnrollmentValidationApi;
import gn.lacaeducation.students.application.event.ClassCapacityOverriddenEvent;
import gn.lacaeducation.students.application.event.EnrollmentAbandonedEvent;
import gn.lacaeducation.students.application.event.EnrollmentCancelledEvent;
import gn.lacaeducation.students.application.event.EnrollmentClassChangedEvent;
import gn.lacaeducation.students.application.event.EnrollmentCreatedEvent;
import gn.lacaeducation.students.application.event.EnrollmentDeletionRequestedEvent;
import gn.lacaeducation.students.application.event.EnrollmentValidatedEvent;
import gn.lacaeducation.students.application.port.in.EnrollmentUseCase;
import gn.lacaeducation.students.ClassCapacityPort;
import gn.lacaeducation.students.application.port.out.EnrollmentRepository;
import gn.lacaeducation.students.application.port.out.StudentRepository;
import gn.lacaeducation.students.domain.DepartureReason;
import gn.lacaeducation.students.domain.Enrollment;
import gn.lacaeducation.students.domain.EnrollmentStatus;
import gn.lacaeducation.students.EnrollmentType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.List;

@Service @Transactional @RequiredArgsConstructor
public class InscriptionService implements EnrollmentUseCase, EnrollmentValidationApi {

    private final EnrollmentRepository enrollmentRepository;
    private final ClassCapacityPort classCapacityPort;
    private final ArrearsPort arrearsPort;
    private final ApplicationEventPublisher eventPublisher;
    private final StudentRepository studentRepository;

    @Override
    public Enrollment enroll(EnrollCommand cmd) {
        return create(cmd, cmd.type() != null ? cmd.type() : EnrollmentType.NEW);
    }

    @Override
    public Enrollment reenroll(EnrollCommand cmd) {
        requireNoArrears(cmd.studentId(), cmd.academicYearId());
        return create(cmd, EnrollmentType.RE_ENROLLMENT);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ArrearsSummary> arrears(List<Long> studentIds, Long excludingAcademicYearId) {
        return studentIds.stream()
                .map(id -> {
                    ArrearsPort.ArrearsInfo info = arrearsPort.arrears(id, excludingAcademicYearId);
                    return new ArrearsSummary(id, info.totalDue(), info.invoiceCount());
                })
                .toList();
    }

    /** Même admis, un élève ayant des factures impayées d'une année antérieure ne peut pas être
     * réinscrit (§retour comptable) — ni dans la classe supérieure, ni en redoublant la même classe. */
    private void requireNoArrears(Long studentId, Long academicYearId) {
        ArrearsPort.ArrearsInfo arrears = arrearsPort.arrears(studentId, academicYearId);
        if (arrears.totalDue().signum() > 0) {
            throw new BusinessRuleException(
                    "Cet élève a des factures impayées de l'année précédente — réglez-les avant de le réinscrire.");
        }
    }

    private Enrollment create(EnrollCommand cmd, EnrollmentType type) {
        requireNoActiveEnrollment(cmd.studentId(), cmd.academicYearId());
        Enrollment saved = enrollmentRepository.save(Enrollment.builder()
                .studentId(cmd.studentId()).classId(cmd.classId())
                .academicYearId(cmd.academicYearId())
                .type(type)
                .status(EnrollmentStatus.PENDING).enrolledAt(LocalDate.now())
                // Activé par défaut dès l'inscription (§retour comptable) : seul un appelant qui
                // envoie explicitement false désactive l'accès — l'absence du champ (ancien appelant,
                // appel API direct) n'exclut plus l'élève de la plateforme comme c'était le cas avant.
                .platformAccessOptIn(!Boolean.FALSE.equals(cmd.platformAccessOptIn()))
                .monthlyPaymentOptIn(Boolean.TRUE.equals(cmd.monthlyPaymentOptIn())).build());
        publishCreated(saved);
        return saved;
    }

    @Override
    public Enrollment updatePlatformAccessOptIn(Long id, boolean optIn) {
        Enrollment e = load(id);
        e.setPlatformAccessOptIn(optIn);
        return enrollmentRepository.save(e);
    }

    @Override
    public Enrollment updateMonthlyPaymentOptIn(Long id, boolean optIn) {
        Enrollment e = load(id);
        e.setMonthlyPaymentOptIn(optIn);
        return enrollmentRepository.save(e);
    }

    @Override
    public Enrollment update(Long id, EnrollCommand cmd) {
        Enrollment e = load(id);
        if (e.getStatus() != EnrollmentStatus.PENDING) {
            throw new BusinessRuleException("Only a pending enrollment can be modified: id=" + id);
        }
        boolean yearChanged = !e.getAcademicYearId().equals(cmd.academicYearId());
        boolean classChanged = !e.getClassId().equals(cmd.classId());
        if (yearChanged && enrollmentRepository.existsActiveForStudentYear(e.getStudentId(), cmd.academicYearId())) {
            throw new ConflictException("Student " + e.getStudentId()
                    + " already has an active enrollment for academic year " + cmd.academicYearId());
        }
        Long oldClassId = e.getClassId();
        Long oldAcademicYearId = e.getAcademicYearId();
        e.setClassId(cmd.classId());
        e.setAcademicYearId(cmd.academicYearId());
        if (cmd.type() != null) e.setType(cmd.type());
        Enrollment saved = enrollmentRepository.save(e);
        if (classChanged) {
            // Retour comptable (bug réel) : corriger la classe d'une inscription juste après l'avoir
            // créée (ex. 6ème saisie par erreur au lieu de 7ème, factures déjà générées) régénérait
            // les factures de la nouvelle classe SANS jamais annuler celles de l'ancienne — l'élève se
            // retrouvait avec les deux jeux de factures actifs en même temps. ClassTransferInvoiceListener
            // (déjà utilisé pour un transfert en cours d'année sur une inscription VALIDÉE) annule
            // désormais aussi les factures de l'ancienne classe pour une inscription encore EN ATTENTE.
            eventPublisher.publishEvent(new EnrollmentClassChangedEvent(
                    null, e.getStudentId(), e.getId(), oldClassId, cmd.classId(), oldAcademicYearId));
            // Re-issue the enrollment invoice against the (possibly new) class fee.
            publishCreated(saved);
        }
        return saved;
    }

    @Override
    public Enrollment validate(Long id) {
        return validate(id, false, null);
    }

    @Override
    public Enrollment validate(Long id, boolean overrideCapacity, Long overriddenByUserId) {
        Enrollment e = load(id);
        if (e.getStatus() == EnrollmentStatus.VALIDATED) {
            throw new BusinessRuleException("Enrollment is already validated: id=" + id);
        }
        return doValidate(e, overrideCapacity, overriddenByUserId);
    }

    @Override
    public void validatePaidEnrollment(Long studentId, Long classId) {
        // Validation automatique déclenchée par le paiement (pas d'utilisateur humain dans la boucle) :
        // jamais de dépassement de capacité forcé ici, voir doc de classe de ClassCapacityExceededException.
        enrollmentRepository.findPendingByStudentAndClass(studentId, classId)
                .ifPresent(e -> doValidate(e, false, null));
    }

    /** Shared validation: capacity + one-validated-per-year checks, then transition to VALIDATED.
     * {@code overrideCapacity} ne contourne QUE le contrôle de capacité (jamais la règle "un seul
     * dossier validé par élève et par année", qui reste absolue) — et seulement pour cet appel précis,
     * jamais en augmentant silencieusement {@code Classe.maxCapacity} (§6 cahier des charges). */
    private Enrollment doValidate(Enrollment e, boolean overrideCapacity, Long overriddenByUserId) {
        if (e.getStatus() == EnrollmentStatus.VALIDATED) return e;
        // One validated enrollment per student and academic year
        if (enrollmentRepository.existsValidatedForStudentYear(e.getStudentId(), e.getAcademicYearId())) {
            throw new ConflictException("Student " + e.getStudentId()
                    + " already has a validated enrollment for academic year " + e.getAcademicYearId());
        }
        checkCapacityOrOverride(e.getClassId(), overrideCapacity, overriddenByUserId);
        e.setStatus(EnrollmentStatus.VALIDATED);
        Enrollment saved = enrollmentRepository.save(e);
        eventPublisher.publishEvent(new EnrollmentValidatedEvent(
                null, e.getStudentId(), e.getClassId(), e.getAcademicYearId()));
        return saved;
    }

    /** Verrouille la classe (sérialise les validations concurrentes, §6) puis compare l'effectif
     * validé à sa capacité maximale : au-delà, bloque (ConflictException structurée) sauf si
     * {@code overrideCapacity} est explicitement demandé — dans ce cas, publie un événement d'audit
     * plutôt que de bloquer ou d'augmenter la capacité enregistrée. */
    private void checkCapacityOrOverride(Long classId, boolean overrideCapacity, Long overriddenByUserId) {
        Integer max = classCapacityPort.lockAndGetMaxCapacity(classId);
        if (max == null) return;
        long validated = enrollmentRepository.countByClassIdAndStatus(classId, EnrollmentStatus.VALIDATED);
        if (validated < max) return;
        if (!overrideCapacity) {
            throw new ClassCapacityExceededException(classId, validated, max);
        }
        eventPublisher.publishEvent(new ClassCapacityOverriddenEvent(classId, validated, max, overriddenByUserId));
    }

    @Override
    public Enrollment cancel(Long id) {
        Enrollment e = load(id);
        e.setStatus(EnrollmentStatus.CANCELLED);
        Enrollment saved = enrollmentRepository.save(e);
        eventPublisher.publishEvent(new EnrollmentCancelledEvent(
                null, e.getStudentId(), e.getClassId(), e.getAcademicYearId()));
        return saved;
    }

    @Override
    public Enrollment abandon(Long id, LocalDate departureDate, DepartureReason departureReason, String destinationSchool) {
        Enrollment e = load(id);
        // Un départ en cours d'année ne se déclare que sur une inscription déjà validée — sinon
        // c'est une simple annulation (cancel) qu'il faut utiliser à la place.
        if (e.getStatus() != EnrollmentStatus.VALIDATED) {
            throw new BusinessRuleException(
                    "Seule une inscription validée peut être marquée comme un départ : id=" + id);
        }
        e.setStatus(EnrollmentStatus.ABANDONED);
        e.setDepartureDate(departureDate != null ? departureDate : LocalDate.now());
        e.setDepartureReason(departureReason);
        e.setDestinationSchool(destinationSchool);
        Enrollment saved = enrollmentRepository.save(e);
        eventPublisher.publishEvent(new EnrollmentAbandonedEvent(
                null, e.getStudentId(), e.getClassId(), e.getAcademicYearId()));
        return saved;
    }

    @Override
    public Enrollment transferClass(Long id, Long newClassId) {
        return transferClass(id, newClassId, false, null);
    }

    @Override
    public Enrollment transferClass(Long id, Long newClassId, boolean overrideCapacity, Long overriddenByUserId) {
        Enrollment e = load(id);
        if (e.getStatus() != EnrollmentStatus.VALIDATED) {
            throw new BusinessRuleException(
                    "Seule une inscription validée peut être transférée vers une autre classe : id=" + id);
        }
        if (e.getClassId().equals(newClassId)) {
            throw new BusinessRuleException("L'élève est déjà inscrit dans cette classe.");
        }
        checkCapacityOrOverride(newClassId, overrideCapacity, overriddenByUserId);
        Long oldClassId = e.getClassId();
        e.setClassId(newClassId);
        Enrollment saved = enrollmentRepository.save(e);
        eventPublisher.publishEvent(new EnrollmentClassChangedEvent(
                null, e.getStudentId(), e.getId(), oldClassId, newClassId, e.getAcademicYearId()));
        return saved;
    }

    @Override @Transactional(readOnly = true)
    public Enrollment findById(Long id) { return load(id); }

    @Override @Transactional(readOnly = true)
    public List<Enrollment> findByStudent(Long studentId) { return enrollmentRepository.findByStudentId(studentId); }

    @Override @Transactional(readOnly = true)
    public List<Enrollment> findByClass(Long classId) { return enrollmentRepository.findByClassId(classId); }

    @Override @Transactional(readOnly = true)
    public List<Enrollment> findByAcademicYear(Long academicYearId) { return enrollmentRepository.findByAcademicYearId(academicYearId); }

    @Override @Transactional(readOnly = true)
    public List<Enrollment> search(Long studentId, Long classId, Long academicYearId, EnrollmentStatus status) {
        // §retour comptable : un élève archivé n'a plus rien à gérer activement — son inscription ne
        // doit plus apparaître dans les listes de travail courantes (studentRepository.existsById
        // applique déjà le filtre "deleted_at IS NULL" via l'entité JPA, aucune requête N+1 lourde
        // attendue vu le volume d'inscriptions par tenant).
        return enrollmentRepository.search(studentId, classId, academicYearId, status).stream()
                .filter(e -> studentRepository.existsById(e.getStudentId()))
                .toList();
    }

    /** §retour fondateur, incident réel en production : une inscription supprimée par erreur (plutôt
     * qu'annulée, voir {@link #cancel}) puis recréée a laissé un jeu de factures fantômes derrière
     * elle — jamais nettoyées, puisqu'une suppression physique ne prévient aucun autre module,
     * contrairement à {@link #cancel}/{@link #abandon}. {@link EnrollmentDeletionRequestedEvent} est
     * publié de façon SYNCHRONE avant la suppression : un éventuel veto (facture déjà présente pour
     * cette année scolaire, voir {@code EnrollmentDeletionGuardListener} côté billing) remonte comme
     * exception et bloque la suppression — {@link #cancel} (statut, jamais de suppression physique)
     * reste la bonne façon de corriger une inscription dans ce cas. */
    @Override
    public void delete(Long id) {
        Enrollment e = load(id);
        eventPublisher.publishEvent(new EnrollmentDeletionRequestedEvent(
                null, e.getStudentId(), e.getClassId(), e.getAcademicYearId()));
        enrollmentRepository.deleteById(id);
    }

    private void requireNoActiveEnrollment(Long studentId, Long academicYearId) {
        if (enrollmentRepository.existsActiveForStudentYear(studentId, academicYearId)) {
            throw new ConflictException("Student " + studentId
                    + " already has an active enrollment for academic year " + academicYearId
                    + "; cancel it or modify the existing one.");
        }
    }

    private void publishCreated(Enrollment e) {
        eventPublisher.publishEvent(new EnrollmentCreatedEvent(
                e.getStudentId(), e.getClassId(), e.getAcademicYearId(), e.getId(), e.getType()));
    }

    private Enrollment load(Long id) {
        return enrollmentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Enrollment", id));
    }
}
