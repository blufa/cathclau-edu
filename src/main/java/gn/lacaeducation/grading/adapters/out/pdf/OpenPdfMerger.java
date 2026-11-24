package gn.lacaeducation.grading.adapters.out.pdf;

import com.lowagie.text.Document;
import com.lowagie.text.pdf.PdfCopy;
import com.lowagie.text.pdf.PdfImportedPage;
import com.lowagie.text.pdf.PdfReader;
import gn.lacaeducation.grading.application.port.out.PdfMergerPort;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.util.List;

/** Concatène des PDF déjà générés (une "planche" imprimable d'un coup) via {@link PdfCopy}
 * (OpenPDF) — copie les pages telles quelles, sans les re-rendre, donc sans risque de divergence
 * avec le PDF individuel déjà validé. */
@Component
class OpenPdfMerger implements PdfMergerPort {

    @Override
    public byte[] merge(List<byte[]> pdfs) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document();
        try {
            PdfCopy copy = new PdfCopy(document, out);
            document.open();
            // OpenPDF refuse de fermer un document sans aucune page (IOException) — cas réel : classe
            // sans aucun bulletin encore généré, "Imprimer tous les bulletins" cliqué trop tôt.
            // newPage() seul ne suffit pas : une page ne se matérialise qu'avec du contenu ajouté.
            if (pdfs.isEmpty()) document.add(new com.lowagie.text.Paragraph(" "));
            for (byte[] pdf : pdfs) {
                PdfReader reader = new PdfReader(pdf);
                int pages = reader.getNumberOfPages();
                for (int i = 1; i <= pages; i++) {
                    PdfImportedPage page = copy.getImportedPage(reader, i);
                    copy.addPage(page);
                }
                reader.close();
            }
            document.close();
            return out.toByteArray();
        } catch (java.io.IOException | com.lowagie.text.DocumentException e) {
            if (document.isOpen()) document.close();
            throw new RuntimeException("Échec de la fusion des PDF en une planche", e);
        }
    }
}
