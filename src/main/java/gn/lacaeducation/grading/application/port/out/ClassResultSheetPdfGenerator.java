package gn.lacaeducation.grading.application.port.out;

import java.math.BigDecimal;
import java.util.List;

/**
 * Fiche de résultat d'une classe (§retour fondateur, "Le Principal") : contrairement au
 * centralisateur ({@link ClassCentralizerPdfGenerator}/{@link MonthlyClassCentralizerPdfGenerator},
 * désormais classé par ordre alphabétique et détaillé par matière), cette fiche ne porte que le
 * strict nécessaire pour un classement — N°, Matricule, Prénoms et Nom, Moyenne, Rang — classée par
 * ordre de MÉRITE. Commune au mensuel et au semestriel/annuel : seule la donnée en entrée diffère
 * (voir {@code MonthlyReportCardService#classResultSheetPdf} et
 * {@code ReportCardService#classResultSheetPdf}), jamais un second gabarit visuel par cas.
 */
public interface ClassResultSheetPdfGenerator {

    byte[] generate(ClassResultSheet sheet);

    record ResultRow(String studentNumber, String studentName, BigDecimal overallAverage, Integer rank) {}

    /** {@code periodLabel} : "Novembre 2026" pour une fiche mensuelle, {@code null} pour une fiche
     * semestrielle/annuelle (l'année scolaire dans {@code schoolYear} suffit alors). */
    record ClassResultSheet(Long tenantId, String className, String levelLabel, String schoolYear,
                             String periodLabel, List<ResultRow> rows) {}
}
