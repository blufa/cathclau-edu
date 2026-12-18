package gn.lacaeducation.payroll.adapters.out;

import gn.lacaeducation.academics.AcademicsDataProvider;
import gn.lacaeducation.academics.ClassPublicInfo;
import gn.lacaeducation.payments.SchoolCollectionStatsProvider;
import gn.lacaeducation.payroll.SchoolPayrollStatsProvider.MonthlyFinancialSummary;
import gn.lacaeducation.payroll.SchoolPayrollStatsProvider.PayrollMassSummary;
import gn.lacaeducation.payroll.SchoolPayrollStatsProvider.TeacherSalary;
import gn.lacaeducation.payroll.application.port.out.PayslipRepository;
import gn.lacaeducation.payroll.application.service.PayrollService;
import gn.lacaeducation.payroll.application.service.PayrollService.TeacherSalaryBreakdown;
import gn.lacaeducation.payroll.application.service.SalaryAdvanceService;
import gn.lacaeducation.payroll.domain.EmployeeType;
import gn.lacaeducation.payroll.domain.Payslip;
import gn.lacaeducation.payroll.domain.PayslipStatus;
import gn.lacaeducation.payroll.domain.SalaryAdvance;
import gn.lacaeducation.payroll.domain.SalaryAdvanceStatus;
import gn.lacaeducation.staff.EmployeePublicInfoProvider;
import gn.lacaeducation.staff.TeacherPublicInfoProvider;
import gn.lacaeducation.staff.TeacherPublicInfoProvider.TeacherInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * §retour utilisateur (Vision Fondateur en production) : "Salaire par enseignant" affichait une
 * carte "#35" pour un enseignant supprimé, et un enseignant tout juste créé n'apparaissait pas du
 * tout — les deux venaient du fait que la liste était construite depuis les fiches
 * {@code TeacherCompensation} (paie configurée) plutôt que depuis le référentiel enseignant actuel.
 */
@ExtendWith(MockitoExtension.class)
class SchoolPayrollStatsProviderAdapterTest {

    @Mock PayrollService payrollService;
    @Mock EmployeePublicInfoProvider employeePublicInfoProvider;
    @Mock TeacherPublicInfoProvider teacherPublicInfoProvider;
    @Mock SalaryAdvanceService salaryAdvanceService;
    @Mock AcademicsDataProvider academics;
    @Mock PayslipRepository payslipRepository;
    @Mock SchoolCollectionStatsProvider collectionStatsProvider;
    @InjectMocks SchoolPayrollStatsProviderAdapter adapter;

    @Test
    void teacherSalaries_deletedTeacherWithOrphanedCompensation_neverAppears() {
        // Compensation orpheline pour un enseignant supprimé (id 35) — plus dans le référentiel.
        when(payrollService.teacherSalaryBreakdown(10L, 2026, 11, 9)).thenReturn(List.of(
                new TeacherSalaryBreakdown(35L, new BigDecimal("500000"), new BigDecimal("4500000"))));
        when(teacherPublicInfoProvider.listTeachers(10L)).thenReturn(List.of());

        List<TeacherSalary> result = adapter.teacherSalaries(10L, 2026, 11, 9);

        assertThat(result).isEmpty();
    }

    @Test
    void teacherSalaries_newTeacherWithoutCompensation_appearsWithZero() {
        when(payrollService.teacherSalaryBreakdown(10L, 2026, 11, 9)).thenReturn(List.of());
        when(teacherPublicInfoProvider.listTeachers(10L)).thenReturn(List.of(
                new TeacherInfo(42L, "Fatoumata", "Bah", null, null, null, null, null, null, null)));

        List<TeacherSalary> result = adapter.teacherSalaries(10L, 2026, 11, 9);

        assertThat(result).hasSize(1);
        TeacherSalary t = result.get(0);
        assertThat(t.teacherId()).isEqualTo(42L);
        assertThat(t.teacherName()).isEqualTo("Fatoumata Bah");
        assertThat(t.monthlyPay()).isEqualByComparingTo("0");
        assertThat(t.annualProjection()).isEqualByComparingTo("0");
    }

    @Test
    void teacherSalaries_existingTeacherWithCompensation_showsBreakdownValues() {
        when(payrollService.teacherSalaryBreakdown(10L, 2026, 11, 9)).thenReturn(List.of(
                new TeacherSalaryBreakdown(7L, new BigDecimal("800000"), new BigDecimal("7200000"))));
        when(teacherPublicInfoProvider.listTeachers(10L)).thenReturn(List.of(
                new TeacherInfo(7L, "Mamadou", "Diallo", null, null, null, null, null, null, null)));

        List<TeacherSalary> result = adapter.teacherSalaries(10L, 2026, 11, 9);

        assertThat(result).hasSize(1);
        TeacherSalary t = result.get(0);
        assertThat(t.teacherName()).isEqualTo("Mamadou Diallo");
        assertThat(t.monthlyPay()).isEqualByComparingTo("800000");
        assertThat(t.annualProjection()).isEqualByComparingTo("7200000");
    }

    @Test
    void payrollMassSummary_passesCurrentTeacherIdsToIgnoreOrphanedCompensation() {
        when(teacherPublicInfoProvider.listTeachers(10L)).thenReturn(List.of(
                new TeacherInfo(2L, "Mamadou", "Diallo", null, null, null, null, null, null, null)));
        when(payrollService.teacherPayrollMass(eq(10L), eq(2026), eq(3), any()))
                .thenReturn(new PayrollService.TeacherPayrollMass(BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("900000"), 1,
                        BigDecimal.ZERO, new BigDecimal("900000"), BigDecimal.ZERO));
        when(employeePublicInfoProvider.listEmployees(10L)).thenReturn(List.of());

        PayrollMassSummary summary = adapter.payrollMassSummary(10L, 2026, 3);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Set<Long>> captor = ArgumentCaptor.forClass(Set.class);
        org.mockito.Mockito.verify(payrollService).teacherPayrollMass(eq(10L), eq(2026), eq(3), captor.capture());
        assertThat(captor.getValue()).containsExactly(2L);
        assertThat(summary.teacherCount()).isEqualTo(1);
        assertThat(summary.teacherMonthlyPayroll()).isEqualByComparingTo("900000");
    }

    // §retour comptable : "l'état financier doit tout afficher, même si rien n'a été payé d'abord,
    // c'est juste pour savoir combien doit sortir de la caisse ce mois" — la répartition
    // Maternelle/Primaire/Secondaire/Personnel se base désormais sur les fiches DUES ce mois
    // (VALIDÉES ou PAYÉES, jamais les brouillons), peu importe si déjà payées ou pas ; seul
    // actualPaidSalariesTotal (utilisé par "Encaissé net" côté frontend) reste strictement limité
    // aux fiches réellement PAYÉES, pour ne jamais gonfler un compteur de caisse en temps réel avec
    // de la paie encore due mais pas sortie — écart exact (~7M GNF) signalé par le comptable en
    // novembre quand des fiches d'enseignants validées n'avaient pas encore été marquées payées.

    @Test
    void monthlyFinancialSummary_dueBreakdownIncludesValidatedUnpaid_actualPaidDoesNot() {
        LocalDateTime octoberPeriod = LocalDateTime.of(2026, 10, 1, 0, 0);
        // Payée en octobre : compte dans le dû ET dans le réellement payé (cycle Maternelle).
        Payslip maternelleTeacher = Payslip.builder().employeeType(EmployeeType.TEACHER).teacherId(1L)
                .status(PayslipStatus.PAID).periodStart(octoberPeriod.toLocalDate())
                .netSalary(new BigDecimal("1000000")).paidAt(LocalDateTime.of(2026, 10, 20, 10, 0)).build();
        // Validée pour octobre mais jamais marquée payée : compte dans le dû (cycle Secondaire),
        // jamais dans actualPaidSalariesTotal — c'est exactement le cas qui manquait avant.
        Payslip secondaryTeacherUnpaid = Payslip.builder().employeeType(EmployeeType.TEACHER).teacherId(2L)
                .status(PayslipStatus.VALIDATED).periodStart(octoberPeriod.toLocalDate())
                .netSalary(new BigDecimal("1200000")).paidAt(null).build();
        // Brouillon pour octobre : ne doit compter NULLE PART, même pas dans le dû (montant pas
        // encore fiable/validé).
        Payslip draftTeacher = Payslip.builder().employeeType(EmployeeType.TEACHER).teacherId(3L)
                .status(PayslipStatus.DRAFT).periodStart(octoberPeriod.toLocalDate())
                .netSalary(new BigDecimal("999999")).paidAt(null).build();
        Payslip staffPayslip = Payslip.builder().employeeType(EmployeeType.ADMINISTRATIVE).teacherId(9L)
                .status(PayslipStatus.PAID).periodStart(octoberPeriod.toLocalDate())
                .netSalary(new BigDecimal("300000")).paidAt(LocalDateTime.of(2026, 10, 22, 10, 0)).build();
        // Fiche de septembre (période ET paiement) — ne doit JAMAIS compter dans l'état financier
        // d'octobre (ni dû ni payé).
        Payslip paidLastMonth = Payslip.builder().employeeType(EmployeeType.TEACHER).teacherId(1L)
                .status(PayslipStatus.PAID).periodStart(LocalDateTime.of(2026, 9, 1, 0, 0).toLocalDate())
                .netSalary(new BigDecimal("400000")).paidAt(LocalDateTime.of(2026, 9, 20, 10, 0)).build();
        when(payslipRepository.findByTenantId(10L)).thenReturn(List.of(
                maternelleTeacher, secondaryTeacherUnpaid, draftTeacher, staffPayslip, paidLastMonth));
        // Deux appels distincts : le dû porte sur les enseignants 1 et 2 (validés/payés d'octobre),
        // le réellement payé ne porte que sur l'enseignant 1 (seul payé en octobre).
        when(payrollService.resolveTeacherCycles(List.of(1L, 2L)))
                .thenReturn(java.util.Map.of(1L, "MATERNELLE", 2L, "SECONDAIRE"));
        when(payrollService.resolveTeacherCycles(List.of(1L)))
                .thenReturn(java.util.Map.of(1L, "MATERNELLE"));
        SalaryAdvance inMonth = SalaryAdvance.builder().teacherId(5L).teacherName("Mamadou Diallo")
                .employeeType(EmployeeType.TEACHER).amount(new BigDecimal("300000"))
                .status(SalaryAdvanceStatus.ACTIVE).grantedAt(LocalDateTime.of(2026, 10, 15, 9, 0)).build();
        SalaryAdvance otherMonth = SalaryAdvance.builder().teacherId(6L).teacherName("Fama Camara")
                .employeeType(EmployeeType.TEACHER).amount(new BigDecimal("200000"))
                .status(SalaryAdvanceStatus.ACTIVE).grantedAt(LocalDateTime.of(2026, 9, 15, 9, 0)).build();
        SalaryAdvance cancelledInMonth = SalaryAdvance.builder().teacherId(7L).teacherName("Oumar Bah")
                .employeeType(EmployeeType.TEACHER).amount(new BigDecimal("100000"))
                .status(SalaryAdvanceStatus.CANCELLED).grantedAt(LocalDateTime.of(2026, 10, 20, 9, 0)).build();
        when(salaryAdvanceService.findByTenant(10L)).thenReturn(List.of(inMonth, otherMonth, cancelledInMonth));
        when(academics.findClassesByHeadTeacher(5L)).thenReturn(List.of(
                new ClassPublicInfo(1L, "CM2", "CM2", "NORMALE", null, 5L, "PRIMAIRE")));
        when(collectionStatsProvider.collectedTotal(10L, 2026, 10)).thenReturn(new BigDecimal("4000000"));

        MonthlyFinancialSummary summary = adapter.monthlyFinancialSummary(10L, 2026, 10);

        assertThat(summary.collectedTotal()).isEqualByComparingTo("4000000");
        // Dû : inclut la fiche validée mais pas encore payée (1 200 000).
        assertThat(summary.maternelleTeacherPayroll()).isEqualByComparingTo("1000000");
        assertThat(summary.secondaryTeacherPayroll()).isEqualByComparingTo("1200000");
        assertThat(summary.primaryTeacherPayroll()).isEqualByComparingTo("0");
        assertThat(summary.staffPayroll()).isEqualByComparingTo("300000");
        assertThat(summary.salaryAdvancesTotal()).isEqualByComparingTo("300000");
        // 1 000 000 + 1 200 000 (dû, enseignants) + 300 000 (personnel) + 300 000 (avance d'octobre).
        assertThat(summary.total()).isEqualByComparingTo("2800000");
        // Réellement payé : SEULEMENT la fiche Maternelle (1 000 000) + le personnel (300 000) —
        // jamais les 1 200 000 encore dus mais pas payés de l'enseignant Secondaire.
        assertThat(summary.actualPaidSalariesTotal()).isEqualByComparingTo("1300000");
        assertThat(summary.advances()).hasSize(1);
        assertThat(summary.advances().get(0).employeeName()).isEqualTo("Mamadou Diallo");
        assertThat(summary.advances().get(0).className()).isEqualTo("CM2");
    }

    @Test
    void monthlyFinancialSummary_nonTeacherAdvance_noClassName() {
        when(payslipRepository.findByTenantId(10L)).thenReturn(List.of());
        SalaryAdvance staffAdvance = SalaryAdvance.builder().teacherId(8L).teacherName("Aissatou Sow")
                .employeeType(EmployeeType.ADMINISTRATIVE).amount(new BigDecimal("150000"))
                .status(SalaryAdvanceStatus.ACTIVE).grantedAt(LocalDateTime.of(2026, 10, 5, 9, 0)).build();
        when(salaryAdvanceService.findByTenant(10L)).thenReturn(List.of(staffAdvance));

        MonthlyFinancialSummary summary = adapter.monthlyFinancialSummary(10L, 2026, 10);

        assertThat(summary.advances()).hasSize(1);
        assertThat(summary.advances().get(0).className()).isNull();
    }

    /** §retour fondateur, carte "Solde de caisse cumulé" : cumul depuis toujours, tous mois
     * confondus — jamais limité au mois le plus récent (contrairement à
     * {@link #monthlyFinancialSummary(Long, int, int)}). */
    @Test
    void cumulativePaidPayroll_sumsAllPaidPayslipsAndNonCancelledAdvances_acrossAllMonths() {
        Payslip octoberPaid = Payslip.builder().id(1L).tenantId(10L).status(PayslipStatus.PAID)
                .netSalary(new BigDecimal("1200000")).build();
        Payslip novemberPaid = Payslip.builder().id(2L).tenantId(10L).status(PayslipStatus.PAID)
                .netSalary(new BigDecimal("1300000")).build();
        Payslip stillValidated = Payslip.builder().id(3L).tenantId(10L).status(PayslipStatus.VALIDATED)
                .netSalary(new BigDecimal("900000")).build();
        when(payslipRepository.findByTenantId(10L)).thenReturn(List.of(octoberPaid, novemberPaid, stillValidated));

        SalaryAdvance active = SalaryAdvance.builder().teacherId(1L).amount(new BigDecimal("150000"))
                .status(SalaryAdvanceStatus.ACTIVE).build();
        SalaryAdvance repaid = SalaryAdvance.builder().teacherId(2L).amount(new BigDecimal("100000"))
                .status(SalaryAdvanceStatus.REPAID).build();
        SalaryAdvance cancelled = SalaryAdvance.builder().teacherId(3L).amount(new BigDecimal("999999"))
                .status(SalaryAdvanceStatus.CANCELLED).build();
        when(salaryAdvanceService.findByTenant(10L)).thenReturn(List.of(active, repaid, cancelled));

        BigDecimal result = adapter.cumulativePaidPayroll(10L);

        // 1 200 000 + 1 300 000 (payé, jamais le VALIDATED non payé) + 150 000 + 100 000 (avances
        // actives/remboursées, jamais l'annulée).
        assertThat(result).isEqualByComparingTo("2750000");
    }
}
