package gn.lacaeducation.expenses.adapters.out;

import gn.lacaeducation.expenses.SchoolExpenseStatsProvider;
import gn.lacaeducation.expenses.application.port.out.ExpenseRepository;
import gn.lacaeducation.expenses.domain.Expense;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Objects;

@Component
@RequiredArgsConstructor
class SchoolExpenseStatsProviderAdapter implements SchoolExpenseStatsProvider {

    private final ExpenseRepository expenseRepository;

    @Override
    @Transactional(readOnly = true)
    public BigDecimal cumulativeExpenses(Long tenantId) {
        return expenseRepository.findByTenantId(tenantId).stream()
                .map(Expense::getAmount).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
