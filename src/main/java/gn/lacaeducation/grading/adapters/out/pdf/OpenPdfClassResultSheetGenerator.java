package gn.lacaeducation.grading.adapters.out.pdf;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import gn.lacaeducation.common.TenantInfoProvider;
import gn.lacaeducation.common.TenantPublicInfo;
import gn.lacaeducation.common.pdf.PremiumPageBackground;
import gn.lacaeducation.common.pdf.RoundedCellBorder;
import gn.lacaeducation.common.pdf.SchoolPdfHeader;
import gn.lacaeducation.grading.application.port.out.ClassResultSheetPdfGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

/**
 * Fiche de résultat d'une classe (§retour fondateur, "Le Principal") : N°, Matricule, Prénoms et
 * Nom, Moyenne, Rang — classée par ordre de MÉRITE (contrairement au centralisateur, désormais
 * alphabétique). Reproduit fidèlement le même habillage visuel que la fiche de notes d'une
 * évaluation ({@code OpenPdfAssessmentGradeSheetGenerator}, "tu peux t'inspirer de la fiche de note
 * et reproduire les colonnes") — même fond crème, en-tête, titre encadré de filets or, tableau à
 * coins arrondis, signature — un document à part, pas une variante du centralisateur.
 */
@Component
@RequiredArgsConstructor
class OpenPdfClassResultSheetGenerator implements ClassResultSheetPdfGenerator {

    private static final Color DARK_GREEN = new Color(14, 77, 58);
    private static final Color GOLD = new Color(184, 137, 43);
    private static final Color BORDER = new Color(217, 210, 192);
    private static final Color BORDER_LIGHT = new Color(234, 228, 214);
    private static final Color LABEL_GREY = new Color(138, 122, 85);
    private static final Color TEXT_GREY = new Color(94, 107, 101);
    private static final Color DARK_TEXT = new Color(19, 38, 31);
    private static final Color ROW_STRIPE = new Color(252, 250, 244);
    private static final Color COMPO_TINT = new Color(251, 244, 226);
    private static final Color FAIL_RED = new Color(179, 38, 30);
    private static final Color WHITE = Color.WHITE;

    private static final com.lowagie.text.pdf.BaseFont SANS = gn.lacaeducation.common.pdf.DesignFonts.SANS;
    private static final com.lowagie.text.pdf.BaseFont SANS_BOLD = gn.lacaeducation.common.pdf.DesignFonts.SANS_SEMIBOLD;
    private static final com.lowagie.text.pdf.BaseFont SERIF_BOLD = gn.lacaeducation.common.pdf.DesignFonts.SERIF_BOLD;
    private static final com.lowagie.text.pdf.BaseFont MONO = gn.lacaeducation.common.pdf.DesignFonts.MONO;

    private final TenantInfoProvider tenantInfoProvider;

    @Override
    public byte[] generate(ClassResultSheet sheet) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, mm(15), mm(12), mm(10), mm(16));
        try {
            TenantPublicInfo info = sheet.tenantId() == null ? null
                    : tenantInfoProvider.findTenantInfo(sheet.tenantId()).orElse(null);

            PdfWriter writer = PdfWriter.getInstance(doc, out);
            writer.setPageEvent(new PremiumPageBackground());
            writer.setPageEvent(new gn.lacaeducation.common.pdf.SchoolPdfPageFooter(info, BORDER_LIGHT));
            doc.open();

            header(doc, info);
            titleBar(doc, "Fiche de résultat");
            metaCard(doc, sheet);

            // Classé par le mérite, déjà trié par l'appelant (MonthlyReportCardService/
            // ReportCardService#classResultSheetPdf) — jamais retrié ici, même convention que les
            // autres générateurs de ce module (le service trie, le générateur rend tel quel).
            List<ResultRow> rows = sheet.rows() != null ? sheet.rows() : List.of();
            table(doc, rows);
            signature(doc, info);

            doc.close();
            return out.toByteArray();
        } catch (RuntimeException e) {
            if (doc.isOpen()) {
                doc.close();
            }
            throw e;
        }
    }

    private static void header(Document doc, TenantPublicInfo info) {
        PdfPTable t = new PdfPTable(new float[]{1f});
        t.setWidthPercentage(100);
        t.setSpacingAfter(mm(2.6f));
        PdfPCell row = new PdfPCell();
        row.setBorder(0);
        PdfPTable inner = new PdfPTable(new float[]{1f, 3f});
        inner.setWidthPercentage(100);
        PdfPCell logoCell = new PdfPCell();
        logoCell.setBorder(0);
        logoCell.setFixedHeight(mm(19));
        logoCell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        logoCell.setCellEvent(RoundedCellBorder.fillAndBorder(mm(2), WHITE, BORDER, 0.8f));
        com.lowagie.text.Image logo = info != null ? gn.lacaeducation.common.pdf.SchoolPdfHeader.loadLogo(info.logo()) : null;
        if (logo != null) {
            logo.scaleToFit(mm(16), mm(16));
            logo.setAlignment(Element.ALIGN_MIDDLE);
            logoCell.addElement(logo);
        }
        inner.addCell(logoCell);
        PdfPCell nameCell = new PdfPCell();
        nameCell.setBorder(0);
        nameCell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        nameCell.setPaddingLeft(mm(4));
        nameCell.addElement(new Paragraph(safe(info != null ? info.schoolName() : null, "École"),
                font(SERIF_BOLD, FontFactory.TIMES_BOLD, 14, DARK_GREEN)));
        String addr = info != null ? join(" · ", info.address(), info.city(), "Guinée") : "";
        if (!addr.isBlank()) {
            Paragraph a = new Paragraph(addr, font(SANS, FontFactory.HELVETICA, 8, TEXT_GREY));
            a.setSpacingBefore(1.5f);
            nameCell.addElement(a);
        }
        inner.addCell(nameCell);
        row.addElement(inner);
        t.addCell(row);
        doc.add(t);
    }

    private static void titleBar(Document doc, String title) {
        PdfPTable t = new PdfPTable(new float[]{1f, 0f, 1f});
        t.setWidthPercentage(100);
        t.setSpacingAfter(mm(2.6f));
        t.getDefaultCell().setBorder(0);
        PdfPCell line1 = new PdfPCell();
        line1.setBorder(Rectangle.BOTTOM);
        line1.setBorderColorBottom(GOLD);
        line1.setBorderWidthBottom(0.8f);
        line1.setFixedHeight(mm(9));
        t.addCell(line1);
        PdfPCell titleCell = new PdfPCell(new Phrase(title, font(SERIF_BOLD, FontFactory.TIMES_BOLD, 16, DARK_GREEN)));
        titleCell.setBorder(0);
        titleCell.setHorizontalAlignment(Element.ALIGN_CENTER);
        titleCell.setPadding(0);
        titleCell.setPaddingLeft(mm(3));
        titleCell.setPaddingRight(mm(3));
        titleCell.setNoWrap(true);
        t.addCell(titleCell);
        PdfPCell line2 = new PdfPCell();
        line2.setBorder(Rectangle.BOTTOM);
        line2.setBorderColorBottom(GOLD);
        line2.setBorderWidthBottom(0.8f);
        line2.setFixedHeight(mm(9));
        t.addCell(line2);
        doc.add(t);
    }

    private static void metaCard(Document doc, ClassResultSheet sheet) {
        boolean hasPeriod = sheet.periodLabel() != null && !sheet.periodLabel().isBlank();
        PdfPTable grid = new PdfPTable(hasPeriod ? new float[]{1f, 1f, 1f} : new float[]{1f, 1f});
        grid.setWidthPercentage(100);
        metaCell(grid, "Classe", safe(sheet.className()), true);
        if (hasPeriod) {
            metaCell(grid, "Mois", safe(sheet.periodLabel()), true);
            metaCell(grid, "Année scolaire", safe(sheet.schoolYear()), false);
        } else {
            metaCell(grid, "Année scolaire", safe(sheet.schoolYear()), false);
        }

        PdfPCell outer = new PdfPCell();
        outer.setBorder(0);
        outer.setPadding(0);
        outer.setCellEvent(RoundedCellBorder.fillAndBorder(mm(2.5f), WHITE, BORDER, 0.8f));
        outer.addElement(grid);
        PdfPTable wrapper = new PdfPTable(1);
        wrapper.setWidthPercentage(100);
        wrapper.setSpacingAfter(mm(2.6f));
        wrapper.addCell(outer);
        doc.add(wrapper);
    }

    private static void metaCell(PdfPTable grid, String label, String value, boolean borderRight) {
        PdfPCell c = new PdfPCell();
        c.setPadding(mm(2.2f));
        c.setPaddingLeft(mm(3));
        c.setBorder(0);
        if (borderRight) { c.setBorder(Rectangle.RIGHT); c.setBorderColorRight(BORDER_LIGHT); c.setBorderWidthRight(0.6f); }
        c.addElement(new Paragraph(label.toUpperCase(Locale.FRENCH), font(SANS_BOLD, FontFactory.HELVETICA_BOLD, 6.5f, LABEL_GREY)));
        Paragraph v = new Paragraph(value, font(SANS_BOLD, FontFactory.HELVETICA_BOLD, 11, DARK_TEXT));
        v.setSpacingBefore(1.5f);
        c.addElement(v);
        grid.addCell(c);
    }

    /** N°, Matricule, Prénoms et Nom, Moyenne, Rang — même structure que la fiche de notes
     * (N°/Matricule/Prénoms et nom/Note), une colonne Rang en plus. */
    private static void table(Document doc, List<ResultRow> rows) {
        PdfPTable table = new PdfPTable(new float[]{0.5f, 1.1f, 2.6f, 1.1f, 0.9f});
        table.setWidthPercentage(100);
        headerCell(table, "N°");
        headerCell(table, "Matricule");
        headerCell(table, "Prénoms et nom");
        headerCellTint(table, "Moyenne", GOLD);
        headerCell(table, "Rang");

        boolean zebra = false;
        int n = 1;
        for (ResultRow r : rows) {
            Color bg = zebra ? ROW_STRIPE : WHITE;
            zebra = !zebra;
            bodyCell(table, String.valueOf(n++), Element.ALIGN_CENTER, bg, LABEL_GREY, false);
            bodyCellMono(table, safe(r.studentNumber()), bg);
            bodyCell(table, safe(r.studentName()), Element.ALIGN_LEFT, bg, DARK_TEXT, true);
            Color noteColor = r.overallAverage() != null && r.overallAverage().compareTo(BigDecimal.TEN) < 0 ? FAIL_RED : DARK_GREEN;
            bodyCellMonoTint(table, r.overallAverage() != null ? trimZeros(r.overallAverage()) : "—", COMPO_TINT, noteColor);
            bodyCell(table, r.rank() != null ? rankLabel(r.rank()) : "—", Element.ALIGN_CENTER, bg, DARK_TEXT, true);
        }
        if (rows.isEmpty()) {
            PdfPCell empty = new PdfPCell(new Phrase("Aucun élève dans cette classe.", font(SANS, FontFactory.HELVETICA_OBLIQUE, 9.5f, TEXT_GREY)));
            empty.setColspan(5);
            empty.setHorizontalAlignment(Element.ALIGN_CENTER);
            empty.setPadding(10f);
            table.addCell(empty);
        }
        roundedTable(doc, table, mm(2.6f));
    }

    private static String rankLabel(int rank) {
        return rank == 1 ? "1er" : rank + "e";
    }

    // Une seule ligne de signature (§retour censeur : "on ne peut pas être censeur et principal à la
    // fois") — plus deux cases côte à côte pour la même personne sous deux titres différents.
    private static void signature(Document doc, TenantPublicInfo info) {
        PdfPTable t = new PdfPTable(new float[]{1f});
        t.setWidthPercentage(36);
        t.setHorizontalAlignment(Element.ALIGN_CENTER);
        t.setSpacingBefore(mm(4));
        signatureCell(t, "Le " + SchoolPdfHeader.directorTitle(info), info != null ? info.director() : null);
        doc.add(t);
    }

    private static void signatureCell(PdfPTable table, String label, String name) {
        PdfPCell c = new PdfPCell();
        c.setBorder(0);
        c.setHorizontalAlignment(Element.ALIGN_CENTER);
        Paragraph l = new Paragraph(label, font(SANS_BOLD, FontFactory.HELVETICA_BOLD, 9, DARK_TEXT));
        l.setAlignment(Element.ALIGN_CENTER);
        c.addElement(l);
        PdfPCell blank = new PdfPCell(new Phrase(" ", font(SANS, FontFactory.HELVETICA, 11, WHITE)));
        blank.setBorder(0);
        PdfPTable spacer = new PdfPTable(1);
        spacer.setWidthPercentage(100);
        spacer.addCell(blank);
        c.addElement(spacer);
        PdfPCell lineHolder = new PdfPCell();
        lineHolder.setBorder(Rectangle.TOP);
        lineHolder.setBorderColorTop(new Color(184, 176, 156));
        lineHolder.setBorderWidthTop(0.6f);
        lineHolder.setPadding(0);
        if (name != null && !name.isBlank()) {
            Paragraph n = new Paragraph(name, font(SERIF_BOLD, FontFactory.TIMES_BOLD, 11, DARK_TEXT));
            n.setAlignment(Element.ALIGN_CENTER);
            n.setSpacingBefore(3f);
            lineHolder.addElement(n);
        } else {
            lineHolder.addElement(new Paragraph(" "));
        }
        PdfPTable lineWrapper = new PdfPTable(1);
        lineWrapper.setWidthPercentage(100);
        lineWrapper.setSpacingBefore(5f);
        lineWrapper.addCell(lineHolder);
        c.addElement(lineWrapper);
        table.addCell(c);
    }

    private static void roundedTable(Document doc, PdfPTable inner, float spacingAfter) {
        PdfPCell outer = new PdfPCell(inner);
        outer.setBorder(0);
        outer.setPadding(0);
        outer.setCellEvent(RoundedCellBorder.borderOnly(mm(2.5f), BORDER, 0.8f));
        PdfPTable wrapper = new PdfPTable(1);
        wrapper.setWidthPercentage(100);
        wrapper.setSpacingAfter(spacingAfter);
        wrapper.addCell(outer);
        doc.add(wrapper);
    }

    private static void headerCell(PdfPTable table, String text) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font(SANS_BOLD, FontFactory.HELVETICA_BOLD, 8.5f, WHITE)));
        cell.setBackgroundColor(DARK_GREEN);
        cell.setHorizontalAlignment(Element.ALIGN_CENTER);
        cell.setPadding(3.5f);
        table.addCell(cell);
    }

    private static void headerCellTint(PdfPTable table, String text, Color bg) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font(SANS_BOLD, FontFactory.HELVETICA_BOLD, 8.5f, WHITE)));
        cell.setBackgroundColor(bg);
        cell.setHorizontalAlignment(Element.ALIGN_CENTER);
        cell.setPadding(3.5f);
        table.addCell(cell);
    }

    private static void bodyCell(PdfPTable table, String text, int alignment, Color bg, Color color, boolean bold) {
        PdfPCell cell = new PdfPCell(new Phrase(text, bold
                ? font(SANS_BOLD, FontFactory.HELVETICA_BOLD, 9f, color)
                : font(SANS, FontFactory.HELVETICA, 9f, color)));
        cell.setHorizontalAlignment(alignment);
        cell.setBackgroundColor(bg);
        cell.setPadding(3.5f);
        cell.setBorderColor(new Color(232, 234, 237));
        table.addCell(cell);
    }

    private static void bodyCellMono(PdfPTable table, String text, Color bg) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font(MONO, FontFactory.COURIER, 8.5f, TEXT_GREY)));
        cell.setHorizontalAlignment(Element.ALIGN_LEFT);
        cell.setBackgroundColor(bg);
        cell.setPadding(3.5f);
        cell.setBorderColor(new Color(232, 234, 237));
        table.addCell(cell);
    }

    private static void bodyCellMonoTint(PdfPTable table, String text, Color bg, Color textColor) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font(MONO, FontFactory.COURIER_BOLD, 9.5f, textColor)));
        cell.setHorizontalAlignment(Element.ALIGN_CENTER);
        cell.setBackgroundColor(bg);
        cell.setPadding(3.5f);
        cell.setBorderColor(new Color(232, 234, 237));
        table.addCell(cell);
    }

    private static com.lowagie.text.Font font(com.lowagie.text.pdf.BaseFont base, String fallbackFamily, float size, Color color) {
        if (base != null) {
            com.lowagie.text.Font f = new com.lowagie.text.Font(base, size);
            f.setColor(color);
            return f;
        }
        return FontFactory.getFont(fallbackFamily, size, color);
    }

    private static float mm(float v) { return v * 72f / 25.4f; }

    private static String safe(String s) { return s == null || s.isBlank() ? "—" : s; }

    private static String safe(String s, String fallback) { return s == null || s.isBlank() ? fallback : s; }

    private static String join(String sep, String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null || p.isBlank()) continue;
            if (sb.length() > 0) sb.append(sep);
            sb.append(p);
        }
        return sb.toString();
    }

    private static String trimZeros(BigDecimal v) {
        if (v == null) return "—";
        return v.stripTrailingZeros().toPlainString();
    }
}
