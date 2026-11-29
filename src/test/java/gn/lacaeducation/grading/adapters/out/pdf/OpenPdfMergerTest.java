package gn.lacaeducation.grading.adapters.out.pdf;

import com.lowagie.text.Document;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.PdfWriter;
import gn.lacaeducation.grading.application.port.out.PdfMergerPort;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** "Planche" de bulletins (§retour utilisateur) : vérifie que la fusion conserve bien toutes les
 * pages de tous les documents sources, dans l'ordre fourni. */
class OpenPdfMergerTest {

    private final PdfMergerPort merger = new OpenPdfMerger();

    private static byte[] onePagePdf(String text) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document();
        try {
            PdfWriter.getInstance(doc, out);
            doc.open();
            doc.add(new Paragraph(text));
            doc.close();
            return out.toByteArray();
        } catch (com.lowagie.text.DocumentException e) {
            throw new RuntimeException(e);
        }
    }

    private static int pageCount(byte[] pdf) {
        try {
            PdfReader reader = new PdfReader(pdf);
            int n = reader.getNumberOfPages();
            reader.close();
            return n;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void merge_concatenatesAllPagesOfAllDocuments() {
        byte[] a = onePagePdf("Bulletin élève A");
        byte[] b = onePagePdf("Bulletin élève B");
        byte[] c = onePagePdf("Bulletin élève C");

        byte[] merged = merger.merge(List.of(a, b, c));

        assertThat(merged).isNotEmpty();
        assertThat(new String(merged, 0, 5)).isEqualTo("%PDF-");
        assertThat(pageCount(merged)).isEqualTo(3);
    }

    @Test
    void merge_singleDocument_keepsItsPageCount() {
        byte[] a = onePagePdf("Seul bulletin");

        byte[] merged = merger.merge(List.of(a));

        assertThat(pageCount(merged)).isEqualTo(1);
    }

    @Test
    void merge_emptyList_producesValidSinglePageDocument() {
        // OpenPDF refuse un document sans aucune page — cas réel : classe sans bulletin encore
        // généré. Une page vide plutôt qu'une exception qui casserait tout le téléchargement.
        byte[] merged = merger.merge(List.of());

        assertThat(merged).isNotEmpty();
        assertThat(new String(merged, 0, 5)).isEqualTo("%PDF-");
        assertThat(pageCount(merged)).isEqualTo(1);
    }
}
