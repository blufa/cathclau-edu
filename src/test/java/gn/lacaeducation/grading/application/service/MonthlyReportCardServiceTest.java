package gn.lacaeducation.grading.application.service;

import gn.lacaeducation.academics.AcademicsDataProvider;
import gn.lacaeducation.grading.TeacherNameProvider;
import gn.lacaeducation.grading.application.port.out.AssessmentRepository;
import gn.lacaeducation.grading.application.port.out.ClassSubjectQueryPort;
import gn.lacaeducation.grading.application.port.out.ClassSubjectQueryPort.ClassSubjectInfo;
import gn.lacaeducation.grading.application.port.out.GradeRepository;
import gn.lacaeducation.academics.ClassPublicInfo;
import gn.lacaeducation.grading.application.port.out.ClassCentralizerPdfGenerator.SubjectColumn;
import gn.lacaeducation.grading.application.port.out.MonthlyClassCentralizerPdfGenerator;
import gn.lacaeducation.grading.application.port.out.MonthlyClassCentralizerPdfGenerator.MonthlyCentralizer;
import gn.lacaeducation.grading.application.port.out.MonthlyReportCardPdfGenerator;
import gn.lacaeducation.grading.application.port.out.MonthlyReportCardRepository;
import gn.lacaeducation.grading.domain.*;
import gn.lacaeducation.students.StudentDataProvider;
import gn.lacaeducation.students.StudentPublicInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * §censeur : "évaluation mensuelle" — diagnostic de niveau en cours d'année, saisi dans la période
 * semestrielle en cours (pas une nouvelle période) mais généré dans un sous-domaine totalement séparé
 * du bulletin officiel (jamais la même table), avec appréciation automatique ("pour que son parent
 * puisse savoir si il doit faire des révisions") et appréciation manuelle du censeur conservée d'une
 * régénération à l'autre.
 */
@ExtendWith(MockitoExtension.class)
class MonthlyReportCardServiceTest {

    @Mock AssessmentRepository assessmentRepository;
    @Mock GradeRepository gradeRepository;
    @Mock MonthlyReportCardRepository monthlyReportCardRepository;
    @Mock ClassSubjectQueryPort classSubjectQueryPort;
    @Mock AcademicsDataProvider academicsDataProvider;
    @Mock TeacherNameProvider teacherNameProvider;
    @Mock StudentDataProvider studentDataProvider;
    @Mock MonthlyReportCardPdfGenerator pdfGenerator;
    @Mock MonthlyClassCentralizerPdfGenerator centralizerGenerator;
    @Mock gn.lacaeducation.grading.application.port.out.ClassResultSheetPdfGenerator resultSheetGenerator;
    @Mock gn.lacaeducation.grading.application.port.out.PdfMergerPort pdfMerger;
    @InjectMocks MonthlyReportCardService service;

    private static final YearMonth MONTH = YearMonth.of(2026, 11);

    private Assessment monthlyAssessment(Long id, Long classId, Long subjectId, LocalDate date) {
        return Assessment.builder().id(id).classId(classId).subjectId(subjectId)
                .type(AssessmentType.MONTHLY).date(date).maxScore(BigDecimal.valueOf(20)).build();
    }

    @Test
    void generateForStudent_secondaire_scalesByCoefficient_andSetsAutoAppreciation() {
        Long classId = 1L, studentId = 10L, subjectId = 100L;
        Assessment a = monthlyAssessment(1L, classId, subjectId, LocalDate.of(2026, 11, 12));
        when(assessmentRepository.findByClassId(classId)).thenReturn(List.of(a));
        when(classSubjectQueryPort.findByClassId(classId))
                .thenReturn(List.of(new ClassSubjectInfo(subjectId, BigDecimal.valueOf(2), 5L)));
        when(gradeRepository.findByAssessmentId(1L))
                .thenReturn(List.of(Grade.builder().assessmentId(1L).studentId(studentId).value(BigDecimal.valueOf(18)).build()));
        when(monthlyReportCardRepository.findByStudentIdAndClassIdAndYearMonth(studentId, classId, MONTH)).thenReturn(Optional.empty());
        when(monthlyReportCardRepository.save(any())).thenAnswer(i -> { MonthlyReportCard c = i.getArgument(0); if (c.getId() == null) c.setId(50L); return c; });
        when(monthlyReportCardRepository.saveLine(any())).thenAnswer(i -> i.getArgument(0));

        MonthlyReportCard result = service.generateForStudent(studentId, classId, MONTH);

        // 2 × 18 / 1 = 36.00, overall = 36 / 2 (coef) = 18.00
        assertThat(result.getOverallAverage()).isEqualByComparingTo("18.00");
        assertThat(result.getAutoAppreciation()).contains("Excellent");
        assertThat(result.getYearMonth()).isEqualTo(MONTH);

        ArgumentCaptor<MonthlyReportCardLine> lineCaptor = ArgumentCaptor.forClass(MonthlyReportCardLine.class);
        verify(monthlyReportCardRepository).saveLine(lineCaptor.capture());
        assertThat(lineCaptor.getValue().getSubjectAverage()).isEqualByComparingTo("36.00");
    }

    @Test
    void generateForStudent_lowAverage_appreciationRecommendsRevision() {
        Long classId = 1L, studentId = 10L, subjectId = 100L;
        Assessment a = monthlyAssessment(1L, classId, subjectId, LocalDate.of(2026, 11, 12));
        when(assessmentRepository.findByClassId(classId)).thenReturn(List.of(a));
        when(classSubjectQueryPort.findByClassId(classId))
                .thenReturn(List.of(new ClassSubjectInfo(subjectId, BigDecimal.ONE, 5L)));
        when(gradeRepository.findByAssessmentId(1L))
                .thenReturn(List.of(Grade.builder().assessmentId(1L).studentId(studentId).value(BigDecimal.valueOf(6)).build()));
        when(monthlyReportCardRepository.findByStudentIdAndClassIdAndYearMonth(studentId, classId, MONTH)).thenReturn(Optional.empty());
        when(monthlyReportCardRepository.save(any())).thenAnswer(i -> { MonthlyReportCard c = i.getArgument(0); if (c.getId() == null) c.setId(51L); return c; });
        when(monthlyReportCardRepository.saveLine(any())).thenAnswer(i -> i.getArgument(0));

        MonthlyReportCard result = service.generateForStudent(studentId, classId, MONTH);

        assertThat(result.getOverallAverage()).isEqualByComparingTo("6.00");
        assertThat(result.getAutoAppreciation()).contains("révisions sont nécessaires");
    }

    @Test
    void generateForStudent_appreciationNamesTheWeakSubjects_notJustTheGenericBand() {
        // §retour utilisateur réel : "chaque fois c'est la même appréciation sur tous les
        // bulletins... c'est toi qui dois fournir une appréciation réelle" — la phrase générale par
        // tranche de moyenne doit être complétée par les matières réellement sous la moyenne (10/20).
        Long classId = 1L, studentId = 10L, strongSubjectId = 100L, weakSubjectId = 200L;
        Assessment strong = monthlyAssessment(1L, classId, strongSubjectId, LocalDate.of(2026, 11, 12));
        Assessment weak = monthlyAssessment(2L, classId, weakSubjectId, LocalDate.of(2026, 11, 13));
        when(assessmentRepository.findByClassId(classId)).thenReturn(List.of(strong, weak));
        when(classSubjectQueryPort.findByClassId(classId)).thenReturn(List.of(
                new ClassSubjectInfo(strongSubjectId, BigDecimal.ONE, 5L),
                new ClassSubjectInfo(weakSubjectId, BigDecimal.ONE, 6L)));
        when(gradeRepository.findByAssessmentId(1L))
                .thenReturn(List.of(Grade.builder().assessmentId(1L).studentId(studentId).value(BigDecimal.valueOf(16)).build()));
        when(gradeRepository.findByAssessmentId(2L))
                .thenReturn(List.of(Grade.builder().assessmentId(2L).studentId(studentId).value(BigDecimal.valueOf(5)).build()));
        when(academicsDataProvider.subjectLabels(java.util.Set.of(weakSubjectId))).thenReturn(java.util.Map.of(weakSubjectId, "Chimie"));
        when(monthlyReportCardRepository.findByStudentIdAndClassIdAndYearMonth(studentId, classId, MONTH)).thenReturn(Optional.empty());
        when(monthlyReportCardRepository.save(any())).thenAnswer(i -> { MonthlyReportCard c = i.getArgument(0); if (c.getId() == null) c.setId(54L); return c; });
        when(monthlyReportCardRepository.saveLine(any())).thenAnswer(i -> i.getArgument(0));

        MonthlyReportCard result = service.generateForStudent(studentId, classId, MONTH);

        assertThat(result.getAutoAppreciation()).contains("Chimie");
    }

    @Test
    void generateForStudent_usesAssessmentCoefficient_notTheClassSubjectCatalogOne() {
        // §retour utilisateur réel : "la somme des coefficients est 16, alors que ça doit être 12,
        // il a pris les coefficients du lycée, dont Mathématique est égal à 4... il doit prendre et
        // afficher les coefficients qui sont sur l'évaluation, pas sur la matière" — le référentiel
        // de classe peut être erroné (import du mauvais cycle) ; l'évaluation reste la seule source
        // fiable du coefficient réellement appliqué ce mois-ci.
        Long classId = 1L, studentId = 10L, subjectId = 100L;
        Assessment a = monthlyAssessment(1L, classId, subjectId, LocalDate.of(2026, 11, 12));
        a.setCoefficient(BigDecimal.valueOf(2));
        when(assessmentRepository.findByClassId(classId)).thenReturn(List.of(a));
        // Référentiel de classe (catalogue) erroné : coefficient 4 (lycée) au lieu de 2 (collège).
        when(classSubjectQueryPort.findByClassId(classId))
                .thenReturn(List.of(new ClassSubjectInfo(subjectId, BigDecimal.valueOf(4), 5L)));
        when(gradeRepository.findByAssessmentId(1L))
                .thenReturn(List.of(Grade.builder().assessmentId(1L).studentId(studentId).value(BigDecimal.TEN).build()));
        when(monthlyReportCardRepository.findByStudentIdAndClassIdAndYearMonth(studentId, classId, MONTH)).thenReturn(Optional.empty());
        when(monthlyReportCardRepository.save(any())).thenAnswer(i -> { MonthlyReportCard c = i.getArgument(0); if (c.getId() == null) c.setId(53L); return c; });
        when(monthlyReportCardRepository.saveLine(any())).thenAnswer(i -> i.getArgument(0));

        service.generateForStudent(studentId, classId, MONTH);

        ArgumentCaptor<MonthlyReportCardLine> lineCaptor = ArgumentCaptor.forClass(MonthlyReportCardLine.class);
        verify(monthlyReportCardRepository).saveLine(lineCaptor.capture());
        assertThat(lineCaptor.getValue().getCoefficient()).isEqualByComparingTo("2");
        assertThat(lineCaptor.getValue().getSubjectAverage()).isEqualByComparingTo("20.00");
    }

    @Test
    void generateForStudent_subjectAssessedButNotYetGraded_countsAsZeroInsteadOfBeingOmitted() {
        // §retour censeur réel : "les élèves qui ont fait 3 évaluations sont devant par rapport à
        // ceux qui ont fait 4, ce qui n'est pas normal" — une matière avec une évaluation mensuelle
        // créée mais pas encore notée ne doit jamais disparaître de la carte d'un élève (diviseur
        // artificiellement réduit, moyenne faussement avantagée) : elle compte 0 jusqu'à saisie.
        Long classId = 1L, studentId = 10L, gradedSubjectId = 100L, ungradedSubjectId = 200L;
        Assessment graded = monthlyAssessment(1L, classId, gradedSubjectId, LocalDate.of(2026, 11, 12));
        Assessment ungraded = monthlyAssessment(2L, classId, ungradedSubjectId, LocalDate.of(2026, 11, 13));
        when(assessmentRepository.findByClassId(classId)).thenReturn(List.of(graded, ungraded));
        when(classSubjectQueryPort.findByClassId(classId)).thenReturn(List.of(
                new ClassSubjectInfo(gradedSubjectId, BigDecimal.valueOf(2), 5L),
                new ClassSubjectInfo(ungradedSubjectId, BigDecimal.ONE, 6L)));
        when(gradeRepository.findByAssessmentId(1L))
                .thenReturn(List.of(Grade.builder().assessmentId(1L).studentId(studentId).value(BigDecimal.TEN).build()));
        when(gradeRepository.findByAssessmentId(2L)).thenReturn(List.of());
        when(monthlyReportCardRepository.findByStudentIdAndClassIdAndYearMonth(studentId, classId, MONTH)).thenReturn(Optional.empty());
        when(monthlyReportCardRepository.save(any())).thenAnswer(i -> { MonthlyReportCard c = i.getArgument(0); if (c.getId() == null) c.setId(52L); return c; });
        when(monthlyReportCardRepository.saveLine(any())).thenAnswer(i -> i.getArgument(0));

        MonthlyReportCard result = service.generateForStudent(studentId, classId, MONTH);

        // 2 × 10 = 20.00 (matière notée) + 0.00 (pas encore notée) = 20.00 / (2 + 1) = 6.67
        assertThat(result.getOverallAverage()).isEqualByComparingTo("6.67");

        ArgumentCaptor<MonthlyReportCardLine> lineCaptor = ArgumentCaptor.forClass(MonthlyReportCardLine.class);
        verify(monthlyReportCardRepository, times(2)).saveLine(lineCaptor.capture());
        MonthlyReportCardLine ungradedLine = lineCaptor.getAllValues().stream()
                .filter(l -> l.getSubjectId().equals(ungradedSubjectId)).findFirst().orElseThrow();
        assertThat(ungradedLine.getSubjectAverage()).isEqualByComparingTo("0.00");
        assertThat(ungradedLine.getCoefficient()).isEqualByComparingTo("1");
    }

    @Test
    void regenerating_preservesExistingManualComment() {
        Long classId = 1L, studentId = 10L, subjectId = 100L;
        Assessment a = monthlyAssessment(1L, classId, subjectId, LocalDate.of(2026, 11, 12));
        when(assessmentRepository.findByClassId(classId)).thenReturn(List.of(a));
        when(classSubjectQueryPort.findByClassId(classId))
                .thenReturn(List.of(new ClassSubjectInfo(subjectId, BigDecimal.ONE, 5L)));
        when(gradeRepository.findByAssessmentId(1L))
                .thenReturn(List.of(Grade.builder().assessmentId(1L).studentId(studentId).value(BigDecimal.valueOf(15)).build()));
        MonthlyReportCard existing = MonthlyReportCard.builder().id(42L).studentId(studentId).classId(classId)
                .yearMonth(MONTH).comment("Bon trimestre, continue comme ça").build();
        when(monthlyReportCardRepository.findByStudentIdAndClassIdAndYearMonth(studentId, classId, MONTH)).thenReturn(Optional.of(existing));
        ArgumentCaptor<MonthlyReportCard> cardCaptor = ArgumentCaptor.forClass(MonthlyReportCard.class);
        when(monthlyReportCardRepository.save(cardCaptor.capture())).thenAnswer(i -> { MonthlyReportCard c = i.getArgument(0); if (c.getId() == null) c.setId(52L); return c; });
        when(monthlyReportCardRepository.saveLine(any())).thenAnswer(i -> i.getArgument(0));

        service.generateForStudent(studentId, classId, MONTH);

        // La ligne existante (id=42) est réutilisée (UPDATE), jamais supprimée puis réinsérée — sinon
        // l'ordre de flush par défaut d'Hibernate (INSERT avant DELETE) viole la contrainte unique
        // (student_id, class_id, year_month), voir persistWithLines.
        verify(monthlyReportCardRepository).deleteLinesByMonthlyReportCardId(42L);
        verify(monthlyReportCardRepository, never()).deleteById(any());
        assertThat(cardCaptor.getValue().getId()).isEqualTo(42L);
        assertThat(cardCaptor.getValue().getComment()).isEqualTo("Bon trimestre, continue comme ça");
    }

    @Test
    void setComment_updatesOnlyComment() {
        MonthlyReportCard existing = MonthlyReportCard.builder().id(1L).overallAverage(BigDecimal.TEN).build();
        when(monthlyReportCardRepository.findById(1L)).thenReturn(Optional.of(existing));
        when(monthlyReportCardRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        MonthlyReportCard result = service.setComment(1L, "Peut mieux faire en mathématiques");

        assertThat(result.getComment()).isEqualTo("Peut mieux faire en mathématiques");
        assertThat(result.getOverallAverage()).isEqualByComparingTo("10");
    }

    @Test
    void generateForClass_onlyConsidersStudentsWithAMonthlyGrade() {
        Long classId = 1L, subjectId = 100L;
        Assessment a = monthlyAssessment(1L, classId, subjectId, LocalDate.of(2026, 11, 12));
        when(assessmentRepository.findByClassId(classId)).thenReturn(List.of(a));
        when(gradeRepository.findByAssessmentId(1L)).thenReturn(List.of(
                Grade.builder().assessmentId(1L).studentId(10L).value(BigDecimal.valueOf(12)).build(),
                Grade.builder().assessmentId(1L).studentId(20L).value(BigDecimal.valueOf(14)).build()));
        when(classSubjectQueryPort.findByClassId(classId))
                .thenReturn(List.of(new ClassSubjectInfo(subjectId, BigDecimal.ONE, 5L)));
        when(monthlyReportCardRepository.findByStudentIdAndClassIdAndYearMonth(any(), eq(classId), eq(MONTH))).thenReturn(Optional.empty());
        when(monthlyReportCardRepository.save(any())).thenAnswer(i -> { MonthlyReportCard c = i.getArgument(0); if (c.getId() == null) c.setId((long) (Math.random() * 1000)); return c; });
        when(monthlyReportCardRepository.saveLine(any())).thenAnswer(i -> i.getArgument(0));

        List<MonthlyReportCard> cards = service.generateForClass(classId, MONTH);

        assertThat(cards).hasSize(2);
        assertThat(cards).extracting(MonthlyReportCard::getStudentId).containsExactlyInAnyOrder(10L, 20L);
    }

    @Test
    void classCentralizerPdf_buildsSubjectColumnsAndRowsSortedAlphabetically_noNewComputation() {
        Long classId = 1L;
        // Rang 1 = Camara (meilleure moyenne), rang 2 = Bah — volontairement l'INVERSE de l'ordre
        // alphabétique, pour prouver que le tri est bien par nom, pas par mérite (§retour fondateur,
        // "Le Principal" : "pas de classement par ordre de mérite, mais plutôt par ordre
        // alphabétique" — le rang par mérite reste affiché dans sa propre colonne, voir
        // classResultSheetPdf pour le document trié par mérite).
        MonthlyReportCard first = MonthlyReportCard.builder().id(50L).tenantId(9L).studentId(10L).classId(classId)
                .yearMonth(MONTH).overallAverage(BigDecimal.valueOf(16)).rank(1).build();
        MonthlyReportCard second = MonthlyReportCard.builder().id(51L).tenantId(9L).studentId(20L).classId(classId)
                .yearMonth(MONTH).overallAverage(BigDecimal.valueOf(12)).rank(2).build();
        when(monthlyReportCardRepository.findByClassIdAndYearMonth(classId, MONTH)).thenReturn(List.of(first, second));
        when(academicsDataProvider.subjectLabels(any())).thenReturn(java.util.Map.of(100L, "Mathématiques"));
        when(academicsDataProvider.findClass(classId))
                .thenReturn(Optional.of(new ClassPublicInfo(classId, "6ème A", "Collège", "NORMALE", null, null, "COLLEGE")));
        when(academicsDataProvider.currentAcademicYearLabel(9L)).thenReturn(Optional.of("2026-2027"));
        when(studentDataProvider.findStudent(10L)).thenReturn(Optional.of(
                new StudentPublicInfo(10L, 9L, "Moussa", "Camara", null, null, "MAT-2", null, null, null, null)));
        when(studentDataProvider.findStudent(20L)).thenReturn(Optional.of(
                new StudentPublicInfo(20L, 9L, "Awa", "Bah", null, null, "MAT-1", null, null, null, null)));
        // Coefficient et matières pris sur les lignes réellement générées (jamais une relecture de
        // classSubjectQueryPort, qui peut avoir changé ou être incomplète depuis la génération) — note
        // 15 × coef 3 = 45 stocké en interne, mais ré-affichée normalisée (÷3) dans le centralisateur,
        // même calcul que le bulletin individuel (OpenPdfMonthlyReportCardGenerator#normalized).
        when(monthlyReportCardRepository.findLines(50L)).thenReturn(List.of(
                MonthlyReportCardLine.builder().monthlyReportCardId(50L).subjectId(100L)
                        .subjectAverage(BigDecimal.valueOf(45)).coefficient(BigDecimal.valueOf(3)).build()));
        when(monthlyReportCardRepository.findLines(51L)).thenReturn(List.of(
                MonthlyReportCardLine.builder().monthlyReportCardId(51L).subjectId(100L)
                        .subjectAverage(BigDecimal.valueOf(30)).coefficient(BigDecimal.valueOf(3)).build()));
        when(centralizerGenerator.generate(any())).thenReturn(new byte[]{1, 2, 3});

        byte[] pdf = service.classCentralizerPdf(classId, MONTH);

        assertThat(pdf).isEqualTo(new byte[]{1, 2, 3});
        ArgumentCaptor<MonthlyCentralizer> captor = ArgumentCaptor.forClass(MonthlyCentralizer.class);
        verify(centralizerGenerator).generate(captor.capture());
        MonthlyCentralizer data = captor.getValue();

        assertThat(data.tenantId()).isEqualTo(9L);
        assertThat(data.className()).isEqualTo("6ème A (Collège)");
        assertThat(data.levelLabel()).isEqualTo("Collège");
        assertThat(data.schoolYear()).isEqualTo("2026-2027");
        assertThat(data.monthLabel()).isEqualTo("Novembre 2026");
        assertThat(data.subjects()).extracting(SubjectColumn::subjectName).containsExactly("Mathématiques");
        assertThat(data.subjects().get(0).coefficient()).isEqualByComparingTo("3");

        // Jamais de nouveau calcul de moyenne/rang : les valeurs des MonthlyReportCard existants sont
        // reprises telles quelles, mais l'ORDRE DES LIGNES suit l'alphabet (BAH avant CAMARA), pas le
        // rang (qui donnerait CAMARA avant BAH).
        assertThat(data.rows()).extracting(gn.lacaeducation.grading.application.port.out.MonthlyClassCentralizerPdfGenerator.MonthlyStudentBlock::studentId)
                .containsExactly(20L, 10L);
        assertThat(data.rows().get(0).studentName()).isEqualTo("BAH Awa");
        assertThat(data.rows().get(0).overallAverage()).isEqualByComparingTo("12");
        assertThat(data.rows().get(0).rank()).isEqualTo(2);
        assertThat(data.rows().get(1).studentName()).isEqualTo("CAMARA Moussa");
        assertThat(data.rows().get(1).rank()).isEqualTo(1);
        assertThat(data.rows().get(1).averageBySubject().get(100L)).isEqualByComparingTo("15");
        verify(monthlyReportCardRepository, never()).save(any());
    }

    @Test
    void classCentralizerPdf_studentWithoutLine_hasEmptyAverageMap() {
        Long classId = 1L;
        MonthlyReportCard card = MonthlyReportCard.builder().id(60L).tenantId(9L).studentId(30L).classId(classId)
                .yearMonth(MONTH).overallAverage(null).rank(null).build();
        when(monthlyReportCardRepository.findByClassIdAndYearMonth(classId, MONTH)).thenReturn(List.of(card));
        when(academicsDataProvider.subjectLabels(any())).thenReturn(java.util.Map.of());
        when(academicsDataProvider.findClass(classId)).thenReturn(Optional.empty());
        when(studentDataProvider.findStudent(30L)).thenReturn(Optional.empty());
        when(monthlyReportCardRepository.findLines(60L)).thenReturn(List.of());
        when(centralizerGenerator.generate(any())).thenReturn(new byte[0]);

        service.classCentralizerPdf(classId, MONTH);

        ArgumentCaptor<MonthlyCentralizer> captor = ArgumentCaptor.forClass(MonthlyCentralizer.class);
        verify(centralizerGenerator).generate(captor.capture());
        MonthlyCentralizer data = captor.getValue();
        assertThat(data.rows()).hasSize(1);
        assertThat(data.rows().get(0).studentName()).isEqualTo("Élève #30");
        assertThat(data.rows().get(0).averageBySubject()).isEmpty();
    }

    @Test
    void classResultSheetPdf_sortsByMerit_notAlphabetically() {
        // §retour fondateur ("Le Principal") : contrairement au centralisateur (désormais
        // alphabétique), la fiche de résultat du mois reste classée par ordre de MÉRITE.
        Long classId = 1L;
        MonthlyReportCard best = MonthlyReportCard.builder().id(50L).tenantId(9L).studentId(10L).classId(classId)
                .yearMonth(MONTH).overallAverage(BigDecimal.valueOf(16)).rank(1).build();
        MonthlyReportCard second = MonthlyReportCard.builder().id(51L).tenantId(9L).studentId(20L).classId(classId)
                .yearMonth(MONTH).overallAverage(BigDecimal.valueOf(12)).rank(2).build();
        // Volontairement renvoyés dans le désordre par le repository — la fiche doit les retrier
        // par rang elle-même, jamais faire confiance à l'ordre reçu.
        when(monthlyReportCardRepository.findByClassIdAndYearMonth(classId, MONTH)).thenReturn(List.of(second, best));
        when(academicsDataProvider.findClass(classId))
                .thenReturn(Optional.of(new ClassPublicInfo(classId, "6ème A", "Collège", "NORMALE", null, null, "COLLEGE")));
        when(academicsDataProvider.currentAcademicYearLabel(9L)).thenReturn(Optional.of("2026-2027"));
        when(studentDataProvider.findStudent(10L)).thenReturn(Optional.of(
                new StudentPublicInfo(10L, 9L, "Moussa", "Camara", null, null, "MAT-2", null, null, null, null)));
        when(studentDataProvider.findStudent(20L)).thenReturn(Optional.of(
                new StudentPublicInfo(20L, 9L, "Awa", "Bah", null, null, "MAT-1", null, null, null, null)));
        when(resultSheetGenerator.generate(any())).thenReturn(new byte[]{9});

        byte[] pdf = service.classResultSheetPdf(classId, MONTH);

        assertThat(pdf).isEqualTo(new byte[]{9});
        ArgumentCaptor<gn.lacaeducation.grading.application.port.out.ClassResultSheetPdfGenerator.ClassResultSheet> captor =
                ArgumentCaptor.forClass(gn.lacaeducation.grading.application.port.out.ClassResultSheetPdfGenerator.ClassResultSheet.class);
        verify(resultSheetGenerator).generate(captor.capture());
        var sheet = captor.getValue();

        assertThat(sheet.className()).isEqualTo("6ème A (Collège)");
        assertThat(sheet.periodLabel()).isEqualTo("Novembre 2026");
        // "CAMARA Moussa" (rang 1) reste en premier malgré "BAH Awa" alphabétiquement avant.
        assertThat(sheet.rows()).extracting(gn.lacaeducation.grading.application.port.out.ClassResultSheetPdfGenerator.ResultRow::studentName)
                .containsExactly("CAMARA Moussa", "BAH Awa");
        assertThat(sheet.rows()).extracting(gn.lacaeducation.grading.application.port.out.ClassResultSheetPdfGenerator.ResultRow::rank)
                .containsExactly(1, 2);
    }

    @Test
    @SuppressWarnings("unchecked")
    void classBulletinsBulkPdf_sortsByRankThenMergesEachStudentsIndividualPdf() {
        Long classId = 1L;
        // Volontairement renvoyés dans le désordre par le repository, comme le centralisateur — la
        // planche doit toujours suivre le rang (1er en premier), jamais l'ordre du repository.
        MonthlyReportCard second = MonthlyReportCard.builder().id(51L).studentId(20L).classId(classId).yearMonth(MONTH).rank(2).build();
        MonthlyReportCard first = MonthlyReportCard.builder().id(50L).studentId(10L).classId(classId).yearMonth(MONTH).rank(1).build();
        when(monthlyReportCardRepository.findByClassIdAndYearMonth(classId, MONTH)).thenReturn(List.of(second, first));
        when(monthlyReportCardRepository.findById(50L)).thenReturn(Optional.of(first));
        when(monthlyReportCardRepository.findById(51L)).thenReturn(Optional.of(second));
        when(monthlyReportCardRepository.findLines(50L)).thenReturn(List.of());
        when(monthlyReportCardRepository.findLines(51L)).thenReturn(List.of());
        when(studentDataProvider.findStudent(any())).thenReturn(Optional.empty());
        when(academicsDataProvider.findClass(classId)).thenReturn(Optional.empty());
        when(academicsDataProvider.subjectLabels(any())).thenReturn(java.util.Map.of());
        when(pdfGenerator.generate(any())).thenReturn(new byte[]{1}).thenReturn(new byte[]{2});
        when(pdfMerger.merge(any())).thenReturn(new byte[]{9, 9});

        byte[] result = service.classBulletinsBulkPdf(classId, MONTH);

        assertThat(result).isEqualTo(new byte[]{9, 9});
        ArgumentCaptor<List<byte[]>> captor = ArgumentCaptor.forClass(List.class);
        verify(pdfMerger).merge(captor.capture());
        assertThat(captor.getValue()).containsExactly(new byte[]{1}, new byte[]{2});
    }
}
