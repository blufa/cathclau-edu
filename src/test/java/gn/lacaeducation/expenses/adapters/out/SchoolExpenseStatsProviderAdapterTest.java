package gn.lacaeducation.expenses.adapters.out;

import gn.lacaeducation.expenses.application.port.out.ExpenseRepository;
import gn.lacaeducation.expenses.domain.Expense;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** §retour fondateur, carte "Solde de caisse cumulé" (tableau de bord) : cumul de toutes les
 * dépenses du tenant, tous mois/fiches confondus. */
@ExtendWith(MockitoExtension.class)
class SchoolExpenseStatsProviderAdapterTest {

    @Mock ExpenseRepository expenseRepository;
    @InjectMocks SchoolExpenseStatsProviderAdapter adapter;

    @Test
    void cumulativeExpenses_sumsAllExpenseLines() {
        Expense e1 = Expense.builder().id(1L).tenantId(10L).amount(new BigDecimal("170000000")).build();
        Expense e2 = Expense.builder().id(2L).tenantId(10L).amount(new BigDecimal("88842000")).build();
        when(expenseRepository.findByTenantId(10L)).thenReturn(List.of(e1, e2));

        BigDecimal result = adapter.cumulativeExpenses(10L);

        assertThat(result).isEqualByComparingTo("258842000");
    }

    @Test
    void cumulativeExpenses_noExpenses_isZero() {
        when(expenseRepository.findByTenantId(10L)).thenReturn(List.of());

        assertThat(adapter.cumulativeExpenses(10L)).isEqualByComparingTo("0");
    }
}
