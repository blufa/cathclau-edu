package gn.lacaeducation.grading.adapters.out.pdf;

import gn.lacaeducation.common.TenantInfoProvider;
import gn.lacaeducation.common.TenantPublicInfo;
import gn.lacaeducation.grading.application.port.out.ClassResultSheetPdfGenerator;
import gn.lacaeducation.grading.application.port.out.ClassResultSheetPdfGenerator.ClassResultSheet;
import gn.lacaeducation.grading.application.port.out.ClassResultSheetPdfGenerator.ResultRow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Test de fumée (même raisonnement que {@code OpenPdfMonthlyClassCentralizerGeneratorTest}) :
 * vérifie que la génération ne plante jamais, avec ou sans ligne, avec ou sans mois (fiche
 * mensuelle vs semestrielle/annuelle).
 */
@ExtendWith(MockitoExtension.class)
class OpenPdfClassResultSheetGeneratorTest {

    @Mock TenantInfoProvider tenantInfoProvider;

    private ClassResultSheetPdfGenerator generator() {
        return new OpenPdfClassResultSheetGenerator(tenantInfoProvider);
    }

    @Test
    void generate_noRows_stillProducesValidPdf() {
        ClassResultSheet sheet = new ClassResultSheet(10L, "6ème A", "Collège", "2026-2027", null, List.of());

        byte[] pdf = generator().generate(sheet);

        assertThat(pdf).isNotEmpty();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
    }

    @Test
    void generate_monthlyWithRowsAndTenantBranding_stillProducesValidPdf() {
        when(tenantInfoProvider.findTenantInfo(10L)).thenReturn(Optional.of(
                new TenantPublicInfo(10L, "École Test", null, null, null, null, null, null, null,
                        null, null, null, null, null, null, null, null, null, null, null, null, null, false)));

        List<ResultRow> rows = List.of(
                new ResultRow("MAT-002", "CAMARA Moussa", BigDecimal.valueOf(16), 1),
                new ResultRow("MAT-001", "BAH Awa", BigDecimal.valueOf(12), 2));
        ClassResultSheet sheet = new ClassResultSheet(10L, "6ème A", "Collège", "2026-2027", "Novembre 2026", rows);

        byte[] pdf = generator().generate(sheet);

        assertThat(pdf).isNotEmpty();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
    }

    @Test
    void generate_annualWithoutMonth_stillProducesValidPdf() {
        List<ResultRow> rows = List.of(new ResultRow("MAT-001", "BAH Awa", BigDecimal.valueOf(12), 1));
        ClassResultSheet sheet = new ClassResultSheet(10L, "6ème A", "Collège", "2026-2027", null, rows);

        byte[] pdf = generator().generate(sheet);

        assertThat(pdf).isNotEmpty();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
    }
}
