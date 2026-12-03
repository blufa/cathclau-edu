package gn.lacaeducation.billing.application.service;

import gn.lacaeducation.billing.application.port.in.InvoiceUseCase;
import gn.lacaeducation.billing.domain.Invoice;
import gn.lacaeducation.billing.domain.InvoiceStatus;
import gn.lacaeducation.common.BusinessRuleException;
import gn.lacaeducation.students.application.event.EnrollmentDeletionRequestedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EnrollmentDeletionGuardListenerTest {

    @Mock InvoiceUseCase invoiceUseCase;
    @InjectMocks EnrollmentDeletionGuardListener listener;

    private final EnrollmentDeletionRequestedEvent event = new EnrollmentDeletionRequestedEvent(null, 7L, 20L, 99L);

    /** Régression réelle (§retour fondateur) : une inscription supprimée alors que des factures
     * existent déjà laisse ces factures orphelines pour toujours — c'est exactement ce cas qui doit
     * être bloqué. */
    @Test
    void hasInvoiceForSameAcademicYear_throwsAndBlocksDeletion() {
        Invoice unpaid = Invoice.builder().id(100L).studentId(7L).academicYearId(99L)
                .status(InvoiceStatus.UNPAID).totalAmount(new BigDecimal("50.00")).build();
        when(invoiceUseCase.findByStudentId(7L)).thenReturn(List.of(unpaid));

        assertThatThrownBy(() -> listener.onEnrollmentDeletionRequested(event))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void onlyCancelledInvoices_doesNotBlock() {
        Invoice cancelled = Invoice.builder().id(100L).studentId(7L).academicYearId(99L)
                .status(InvoiceStatus.CANCELLED).totalAmount(new BigDecimal("50.00")).build();
        when(invoiceUseCase.findByStudentId(7L)).thenReturn(List.of(cancelled));

        assertThatCode(() -> listener.onEnrollmentDeletionRequested(event)).doesNotThrowAnyException();
    }

    /** Scopé à l'année scolaire de l'inscription qu'on tente de supprimer — une facture d'une année
     * antérieure (déjà soldée ou non) ne doit jamais bloquer une suppression sans rapport. */
    @Test
    void invoiceFromDifferentAcademicYear_doesNotBlock() {
        Invoice otherYear = Invoice.builder().id(100L).studentId(7L).academicYearId(88L)
                .status(InvoiceStatus.UNPAID).totalAmount(new BigDecimal("50.00")).build();
        when(invoiceUseCase.findByStudentId(7L)).thenReturn(List.of(otherYear));

        assertThatCode(() -> listener.onEnrollmentDeletionRequested(event)).doesNotThrowAnyException();
    }

    @Test
    void noInvoices_doesNotBlock() {
        when(invoiceUseCase.findByStudentId(7L)).thenReturn(List.of());

        assertThatCode(() -> listener.onEnrollmentDeletionRequested(event)).doesNotThrowAnyException();
    }
}
