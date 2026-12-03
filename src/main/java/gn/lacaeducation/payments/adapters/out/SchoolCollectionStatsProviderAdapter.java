package gn.lacaeducation.payments.adapters.out;

import gn.lacaeducation.payments.SchoolCollectionStatsProvider;
import gn.lacaeducation.payments.application.port.out.PaymentRepository;
import gn.lacaeducation.payments.domain.Payment;
import gn.lacaeducation.payments.domain.PaymentChannel;
import gn.lacaeducation.payments.domain.PaymentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Agrège les encaissements réussis d'un tenant par mois civil (§10.2). */
@Component
@RequiredArgsConstructor
class SchoolCollectionStatsProviderAdapter implements SchoolCollectionStatsProvider {

    private final PaymentRepository paymentRepository;

    /** §retour fondateur : "la caisse ne correspond pas, l'écart augmente à chaque paie" — un paiement
     * {@code PAYROLL_DEDUCTION} (retenue "avantage personnel" répercutée sur la facture scolaire d'un
     * enfant de salarié, voir {@code PayrollService#markPaid}) n'est JAMAIS de l'argent physiquement
     * encaissé (voir la Javadoc de {@link PaymentChannel#PAYROLL_DEDUCTION}) : il ne doit jamais gonfler
     * un total d'encaissement réel — sans ce filtre, chaque paie avec une retenue "avantage personnel"
     * ajoutait silencieusement ce montant à l'encaissé affiché, sans qu'aucun argent réel n'entre en
     * caisse, creusant un écart qui grossit à chaque cycle de paie. */
    private boolean isRealCash(Payment p) {
        return p.getChannel() != PaymentChannel.PAYROLL_DEDUCTION;
    }

    @Override
    @Transactional(readOnly = true)
    public List<MonthlyCollection> monthlyCollections(Long tenantId, int months) {
        int window = months > 0 ? months : 6;
        YearMonth current = YearMonth.now();
        YearMonth start = current.minusMonths(window - 1L);

        Map<YearMonth, BigDecimal> byMonth = paymentRepository
                .findByTenantIdAndStatus(tenantId, PaymentStatus.SUCCEEDED).stream()
                .filter(p -> p.getPaidAt() != null && p.getAmount() != null && isRealCash(p))
                .collect(Collectors.groupingBy(
                        p -> YearMonth.from(p.getPaidAt()),
                        Collectors.reducing(BigDecimal.ZERO, Payment::getAmount, BigDecimal::add)));

        List<MonthlyCollection> result = new ArrayList<>();
        for (YearMonth ym = start; !ym.isAfter(current); ym = ym.plusMonths(1)) {
            result.add(new MonthlyCollection(ym.getYear(), ym.getMonthValue(),
                    byMonth.getOrDefault(ym, BigDecimal.ZERO)));
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal collectedTotal(Long tenantId, int year, int month) {
        YearMonth target = YearMonth.of(year, month);
        return paymentRepository.findByTenantIdAndStatus(tenantId, PaymentStatus.SUCCEEDED).stream()
                .filter(p -> p.getPaidAt() != null && p.getAmount() != null && isRealCash(p)
                        && YearMonth.from(p.getPaidAt()).equals(target))
                .map(Payment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, BigDecimal> payrollDeductionAmountsByInvoice(Long tenantId) {
        return paymentRepository.findByTenantIdAndStatus(tenantId, PaymentStatus.SUCCEEDED).stream()
                .filter(p -> p.getChannel() == PaymentChannel.PAYROLL_DEDUCTION
                        && p.getInvoiceId() != null && p.getAmount() != null)
                .collect(Collectors.groupingBy(Payment::getInvoiceId,
                        Collectors.reducing(BigDecimal.ZERO, Payment::getAmount, BigDecimal::add)));
    }

    @Override
    @Transactional(readOnly = true)
    public List<DailyCollectionLine> dailyCollectionLines(Long tenantId, LocalDate date) {
        return paymentRepository.findByPaidAtBetween(date.atStartOfDay(), date.plusDays(1).atStartOfDay().minusNanos(1))
                .stream()
                .filter(p -> p.getStatus() == PaymentStatus.SUCCEEDED)
                .filter(p -> tenantId.equals(p.getTenantId()))
                .map(p -> new DailyCollectionLine(p.getId(), p.getStudentId(), p.getAmount(),
                        p.getChannel() != null ? p.getChannel().name() : null, p.getReference()))
                .toList();
    }
}
