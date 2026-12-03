package gn.lacaeducation.billing.application.service;

import gn.lacaeducation.academics.AcademicsDataProvider;
import gn.lacaeducation.billing.application.port.in.ClassTransferRefundUseCase;
import gn.lacaeducation.billing.application.port.in.InvoiceUseCase;
import gn.lacaeducation.billing.application.port.out.ClassTransferRefundRepository;
import gn.lacaeducation.billing.application.port.out.EnrollmentQueryPort;
import gn.lacaeducation.billing.application.port.out.SchoolFeeRepository;
import gn.lacaeducation.billing.domain.ClassTransferRefund;
import gn.lacaeducation.billing.domain.FeeType;
import gn.lacaeducation.billing.domain.Invoice;
import gn.lacaeducation.billing.domain.InvoiceStatus;
import gn.lacaeducation.common.ResourceNotFoundException;
import gn.lacaeducation.students.StudentDataProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class ClassTransferRefundService implements ClassTransferRefundUseCase {

    private final ClassTransferRefundRepository repo;
    private final StudentDataProvider studentDataProvider;
    private final AcademicsDataProvider academicsDataProvider;
    // ObjectProvider (pas une injection directe) : casse un cycle Spring — InvoiceService dépend déjà
    // (via PayrollDeductionReceiptApi → PaymentService → ReceiptService → OpenPdfReceiptGenerator →
    // BillingPayerDirectoryAdapter) de ClassTransferRefundUseCase, que CE service implémente. Même
    // principe que SalaryAdvanceService#payrollServiceProvider.
    private final ObjectProvider<InvoiceUseCase> invoiceUseCaseProvider;
    private final SchoolFeeRepository schoolFeeRepository;
    private final EnrollmentQueryPort enrollmentQueryPort;
    private static final Set<FeeType> ELIGIBLE_TYPES = Set.of(FeeType.MONTHLY, FeeType.ENROLLMENT, FeeType.RE_ENROLLMENT);

    @Override
    public ClassTransferRefund record(Long tenantId, Long studentId, Long oldClassId, Long newClassId,
                                       BigDecimal amount, String reason) {
        return repo.save(ClassTransferRefund.builder()
                .tenantId(tenantId).studentId(studentId).oldClassId(oldClassId).newClassId(newClassId)
                .amount(amount).reason(reason).createdAt(LocalDateTime.now())
                .build());
    }

    @Override
    @Transactional(readOnly = true)
    public List<ClassTransferRefund> findByStudentId(Long studentId) {
        return repo.findByStudentId(studentId).stream()
                .sorted(Comparator.comparing(ClassTransferRefund::getCreatedAt).reversed())
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ClassTransferRefund> findPendingByStudentId(Long studentId) {
        return findByStudentId(studentId).stream().filter(ClassTransferRefund::isPending).toList();
    }

    @Override
    public ClassTransferRefund markRefunded(Long id) {
        ClassTransferRefund refund = repo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("ClassTransferRefund", id));
        refund.setRefundedAt(LocalDateTime.now());
        return repo.save(refund);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PendingRefund> findAllPending() {
        return repo.findPending().stream().map(this::toPending).toList();
    }

    private PendingRefund toPending(ClassTransferRefund r) {
        var student = studentDataProvider.findStudent(r.getStudentId()).orElse(null);
        String studentName = student != null ? (student.firstName() + " " + student.lastName()).trim() : "Élève #" + r.getStudentId();
        String studentNumber = student != null ? student.studentNumber() : null;
        String oldClassName = r.getOldClassId() != null
                ? academicsDataProvider.findClass(r.getOldClassId()).map(gn.lacaeducation.academics.ClassPublicInfo::label).orElse(null)
                : null;
        String newClassName = r.getNewClassId() != null
                ? academicsDataProvider.findClass(r.getNewClassId()).map(gn.lacaeducation.academics.ClassPublicInfo::label).orElse(null)
                : null;
        return new PendingRefund(r.getId(), r.getStudentId(), studentName, studentNumber,
                oldClassName, newClassName, r.getAmount(), r.getReason(), r.getCreatedAt());
    }

    @Override
    public RetryResult retryCredit(Long id) {
        ClassTransferRefund refund = repo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("ClassTransferRefund", id));
        if (!refund.isPending()) {
            return new RetryResult(id, refund.getStudentId(), BigDecimal.ZERO, refund.getAmount(),
                    "Déjà remboursé — non retenté.");
        }
        // Trop risqué de deviner plus loin si l'élève a depuis été transféré ailleurs : seul le cas
        // où il est encore, MAINTENANT, dans la classe d'arrivée de CE transfert est retenté.
        Long currentClassId = enrollmentQueryPort.findActiveClassId(refund.getStudentId());
        if (refund.getNewClassId() == null || !refund.getNewClassId().equals(currentClassId)) {
            return new RetryResult(id, refund.getStudentId(), BigDecimal.ZERO, refund.getAmount(),
                    "Élève plus dans la classe d'arrivée de ce transfert — à vérifier manuellement.");
        }
        // §retour fondateur, incident réel en production (Mohamed Aboubacar BANGOURA, deux transferts
        // A→B→A) : l'ancien bug d'idempotence (voir le correctif precedent, "generateMonthly ne
        // régénère plus jamais rien dès qu'une facture ANNULÉE du passage précédent existe") avait
        // empêché pour de bon les factures de la classe d'arrivée d'exister — "Toutes les factures
        // sont soldées" affiché alors qu'en réalité aucune mensualité/inscription n'a jamais été
        // recréée pour sa classe actuelle. Les régénère maintenant si besoin (idempotence déjà
        // corrigée ailleurs) AVANT de chercher une facture où reporter le crédit.
        ensureCurrentClassInvoicesExist(refund.getStudentId(), currentClassId);

        InvoiceUseCase invoiceUseCase = invoiceUseCaseProvider.getObject();
        List<Invoice> eligible = invoiceUseCase.findByStudentId(refund.getStudentId()).stream()
                .filter(i -> i.getStatus() == InvoiceStatus.UNPAID || i.getStatus() == InvoiceStatus.PARTIAL)
                .filter(i -> i.getFeeId() != null)
                .filter(i -> schoolFeeRepository.findById(i.getFeeId())
                        .map(f -> ELIGIBLE_TYPES.contains(f.getType())).orElse(false))
                .sorted(Comparator.comparing(Invoice::getIssueDate, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        BigDecimal remaining = refund.getAmount();
        BigDecimal applied = BigDecimal.ZERO;
        for (Invoice inv : eligible) {
            if (remaining.signum() <= 0) break;
            BigDecimal due = inv.getRemainingBalance() != null ? inv.getRemainingBalance() : BigDecimal.ZERO;
            if (due.signum() <= 0) continue;
            BigDecimal toApply = remaining.min(due);
            invoiceUseCase.applyCredit(inv.getId(), toApply, "Transfert de classe (régularisation)");
            remaining = remaining.subtract(toApply);
            applied = applied.add(toApply);
        }

        String outcome;
        if (remaining.signum() <= 0) {
            repo.deleteById(id);
            outcome = "Entièrement réabsorbé en crédit — plus aucun remboursement dû.";
        } else if (applied.signum() > 0) {
            refund.setAmount(remaining);
            repo.save(refund);
            outcome = "Partiellement réabsorbé — reliquat réel encore à rembourser.";
        } else {
            outcome = "Aucune facture éligible trouvée — surplus réel, laissé inchangé.";
        }
        log.info("Transfert de classe (régularisation) : surplus id={} élève id={} — {} GNF réappliqués, {} GNF restants — {}",
                id, refund.getStudentId(), applied, remaining, outcome);
        return new RetryResult(id, refund.getStudentId(), applied, remaining, outcome);
    }

    @Override
    public List<RetryResult> retryAllPending() {
        return repo.findPending().stream().map(r -> retryCredit(r.getId())).toList();
    }

    /** Régénère, pour un frais MENSUALITE/INSCRIPTION/RÉINSCRIPTION de la classe {@code classId},
     * une facture pour {@code studentId} s'il n'en a AUCUNE active — jamais si une existe déjà (idem
     * principe que {@code ClassTransferInvoiceListener}, aucun risque de doublon pour ces frais
     * générés automatiquement par l'application). Ne lève jamais (juste logué) : une configuration
     * incomplète (ex. aucune échéance définie pour le frais) ne doit pas empêcher la régularisation
     * des autres frais de cet élève. */
    private void ensureCurrentClassInvoicesExist(Long studentId, Long classId) {
        InvoiceUseCase invoiceUseCase = invoiceUseCaseProvider.getObject();
        Long academicYearId = enrollmentQueryPort.findActiveAcademicYearId(studentId);
        for (FeeType type : ELIGIBLE_TYPES) {
            for (var fee : schoolFeeRepository.findByClassIdAndType(classId, type)) {
                if (invoiceUseCase.existsActiveByStudentIdAndFeeId(studentId, fee.getId())) continue;
                try {
                    if (type == FeeType.MONTHLY) {
                        invoiceUseCase.generateMonthly(new InvoiceUseCase.GenerateMonthlyCommand(
                                fee.getTenantId(), studentId, fee.getId(), academicYearId));
                    } else {
                        invoiceUseCase.create(new InvoiceUseCase.CreateInvoiceCommand(
                                fee.getTenantId(), studentId, fee.getId(), null, fee.getAmount(), academicYearId));
                    }
                    log.info("Transfert de classe (régularisation) : facture(s) régénérée(s) pour l'élève id={} "
                            + "frais id={} ({})", studentId, fee.getId(), type);
                } catch (RuntimeException ex) {
                    log.warn("Transfert de classe (régularisation) : échec de régénération pour l'élève id={} "
                            + "frais id={} ({}) : {}", studentId, fee.getId(), type, ex.getMessage());
                }
            }
        }
    }
}
