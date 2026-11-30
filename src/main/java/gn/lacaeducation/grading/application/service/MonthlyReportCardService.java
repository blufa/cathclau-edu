package gn.lacaeducation.grading.application.service;

import gn.lacaeducation.academics.AcademicsDataProvider;
import gn.lacaeducation.common.ResourceNotFoundException;
import gn.lacaeducation.common.TenantContext;
import gn.lacaeducation.grading.TeacherNameProvider;
import gn.lacaeducation.grading.application.port.out.AssessmentRepository;
import gn.lacaeducation.grading.application.port.out.ClassSubjectQueryPort;
import gn.lacaeducation.grading.application.port.out.ClassSubjectQueryPort.ClassSubjectInfo;
import gn.lacaeducation.grading.application.port.out.GradeRepository;
import gn.lacaeducation.grading.application.port.out.ClassCentralizerPdfGenerator.SubjectColumn;
import gn.lacaeducation.grading.application.port.out.MonthlyClassCentralizerPdfGenerator;
import gn.lacaeducation.grading.application.port.out.MonthlyClassCentralizerPdfGenerator.MonthlyCentralizer;
import gn.lacaeducation.grading.application.port.out.MonthlyClassCentralizerPdfGenerator.MonthlyStudentBlock;
import gn.lacaeducation.grading.application.port.out.MonthlyReportCardPdfGenerator;
import gn.lacaeducation.grading.application.port.out.MonthlyReportCardPdfGenerator.Line;
import gn.lacaeducation.grading.application.port.out.MonthlyReportCardPdfGenerator.MonthlyReportCardDocument;
import gn.lacaeducation.grading.application.port.out.MonthlyReportCardRepository;
import gn.lacaeducation.grading.application.port.out.PdfMergerPort;
import gn.lacaeducation.grading.domain.*;
import gn.lacaeducation.students.StudentDataProvider;
import gn.lacaeducation.students.StudentPublicInfo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Bulletin de contrôle mensuel (§censeur) : diagnostic de niveau en cours d'année, saisi dans la
 * période semestrielle/trimestrielle en cours (pas une période séparée — voir
 * {@link AssessmentType#MONTHLY}) mais généré et stocké dans un sous-domaine totalement indépendant
 * de {@link ReportCard}/{@code GradeCalculationService} : jamais la même table, jamais agrégé dans
 * le bulletin annuel. Réutilise le même moteur de calcul par matière
 * ({@link SubjectSemesterAverage#computeMonthly}) et la même formule de moyenne générale
 * (Σ moyennes pondérées / Σ coefficients) que le bulletin officiel.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class MonthlyReportCardService {

    private static final int SCALE = 2;

    private final AssessmentRepository assessmentRepository;
    private final GradeRepository gradeRepository;
    private final MonthlyReportCardRepository monthlyReportCardRepository;
    private final ClassSubjectQueryPort classSubjectQueryPort;
    private final AcademicsDataProvider academicsDataProvider;
    private final TeacherNameProvider teacherNameProvider;
    private final StudentDataProvider studentDataProvider;
    private final MonthlyReportCardPdfGenerator pdfGenerator;
    private final MonthlyClassCentralizerPdfGenerator centralizerGenerator;
    private final gn.lacaeducation.grading.application.port.out.ClassResultSheetPdfGenerator resultSheetGenerator;
    private final PdfMergerPort pdfMerger;

    private static final String[] MONTHS_FR = {"Janvier", "Février", "Mars", "Avril", "Mai", "Juin",
            "Juillet", "Août", "Septembre", "Octobre", "Novembre", "Décembre"};

    /** Génère (ou régénère) le bulletin mensuel de tous les élèves ayant au moins une note MONTHLY
     * sur ce mois pour cette classe — même convention que {@code GradeCalculationService} (les
     * élèves concernés sont déduits des notes existantes, pas d'un appel séparé à la liste des
     * inscrits). */
    public List<MonthlyReportCard> generateForClass(Long classId, YearMonth month) {
        List<Assessment> monthly = monthlyAssessments(classId, month);
        List<Long> studentIds = monthly.stream()
                .flatMap(a -> gradeRepository.findByAssessmentId(a.getId()).stream())
                .map(Grade::getStudentId)
                .distinct()
                .toList();
        List<MonthlyReportCard> cards = new ArrayList<>();
        for (Long studentId : studentIds) {
            cards.add(generateForStudent(studentId, classId, month, monthly));
        }
        updateRanks(cards);
        return cards;
    }

    public MonthlyReportCard generateForStudent(Long studentId, Long classId, YearMonth month) {
        MonthlyReportCard saved = generateForStudent(studentId, classId, month, monthlyAssessments(classId, month));
        // Même convention que GradeCalculationService.generateForStudent : un bulletin individuel
        // recalcule le rang pour toute la classe, pour rester cohérent avec les autres élèves.
        updateRanks(findByClass(classId, month));
        return monthlyReportCardRepository.findById(saved.getId()).orElse(saved);
    }

    private MonthlyReportCard generateForStudent(Long studentId, Long classId, YearMonth month, List<Assessment> monthly) {
        List<ClassSubjectInfo> subjectInfos = classSubjectQueryPort.findByClassId(classId);
        Map<Long, BigDecimal> subjectCoeffMap = subjectInfos.stream()
                .collect(Collectors.toMap(ClassSubjectInfo::subjectId, ClassSubjectInfo::coefficient, (a, b) -> a));
        Map<Long, Long> subjectTeacherMap = subjectInfos.stream()
                .filter(i -> i.teacherId() != null)
                .collect(Collectors.toMap(ClassSubjectInfo::subjectId, ClassSubjectInfo::teacherId, (a, b) -> a));

        CycleGroup cycleGroup = resolveCycleGroup(classId);
        Map<Long, List<Assessment>> bySubject = monthly.stream().collect(Collectors.groupingBy(Assessment::getSubjectId));

        List<MonthlyReportCardLine> lines = new ArrayList<>();
        BigDecimal sumWeighted = BigDecimal.ZERO;
        BigDecimal sumCoeffs = BigDecimal.ZERO;

        for (Map.Entry<Long, List<Assessment>> entry : bySubject.entrySet()) {
            Long subjectId = entry.getKey();
            List<Assessment> assessmentsForSubject = entry.getValue();
            List<BigDecimal> values = assessmentsForSubject.stream()
                    .flatMap(a -> gradeRepository.findByAssessmentId(a.getId()).stream())
                    .filter(g -> studentId.equals(g.getStudentId()) && g.getValue() != null)
                    .map(Grade::getValue)
                    .toList();

            // Coefficient de L'ÉVALUATION elle-même (saisi par le professeur à sa création, voir
            // AssessmentForm), jamais celui du référentiel/catalogue de classe : ce dernier peut être
            // erroné ou hérité d'un autre cycle (§retour utilisateur réel : "la somme des coefficients
            // est 16 alors que ça doit être 12, il a pris les coefficients du lycée" pour une classe
            // réellement au collège) — l'évaluation reste la seule source fiable du coefficient
            // réellement appliqué ce mois-ci. Repli sur le référentiel de classe seulement si
            // l'évaluation n'en porte vraiment aucun (ne devrait pas arriver, colonne NOT NULL).
            BigDecimal coef = cycleGroup == CycleGroup.PRIMAIRE ? BigDecimal.ONE
                    : assessmentsForSubject.stream().map(Assessment::getCoefficient)
                            .filter(java.util.Objects::nonNull).findFirst()
                            .orElseGet(() -> subjectCoeffMap.getOrDefault(subjectId, BigDecimal.ONE));
            // Une note pas encore saisie compte pour 0, la matière ne doit jamais disparaître de la
            // carte (§retour censeur réel : "les élèves qui ont fait 3 évaluations sont devant par
            // rapport à ceux qui ont fait 4" — une carte générée avant que tous les professeurs aient
            // fini de saisir donnait un diviseur [somme des coefficients] plus petit aux élèves encore
            // incomplètement notés, avantageant injustement leur moyenne/rang tant que la carte n'est
            // pas régénérée). Toutes les matières ayant au moins une évaluation MENSUELLE ce mois pour
            // la classe (voir `bySubject`, construit à partir de `monthly`, commun à tous les élèves)
            // comptent désormais pour tout le monde, à 0 si pas encore noté.
            BigDecimal avg = values.isEmpty() ? BigDecimal.ZERO.setScale(SCALE, RoundingMode.HALF_UP)
                    : SubjectSemesterAverage.computeMonthly(cycleGroup, coef, values);
            if (avg == null) continue;

            Long teacherId = subjectTeacherMap.get(subjectId);
            String teacherLabel = teacherId != null ? teacherNameProvider.teacherName(teacherId).orElse(null) : null;

            lines.add(MonthlyReportCardLine.builder()
                    .subjectId(subjectId).subjectAverage(avg).coefficient(coef).teacherName(teacherLabel).build());

            sumWeighted = sumWeighted.add(avg);
            sumCoeffs = sumCoeffs.add(coef);
        }

        // Même formule que le bulletin officiel (GradeCalculationService) : la moyenne générale
        // divise par la SOMME DES COEFFICIENTS, jamais par le nombre de matières — les deux ne
        // coïncident qu'en Primaire, où le coefficient est forcé à 1 pour chaque matière.
        BigDecimal overall = sumCoeffs.signum() > 0
                ? sumWeighted.divide(sumCoeffs, SCALE, RoundingMode.HALF_UP)
                : null;

        MonthlyReportCard card = MonthlyReportCard.builder()
                .tenantId(TenantContext.get())
                .studentId(studentId).classId(classId).yearMonth(month)
                .overallAverage(overall).autoAppreciation(autoAppreciation(overall, lines))
                .generatedAt(LocalDateTime.now())
                .build();

        return persistWithLines(card, lines);
    }

    /** Appréciation automatique (§censeur, "pour que son parent puisse savoir si il doit faire des
     * révisions") — réutilise le même barème que le bulletin officiel ({@link GradingScale#honorFor})
     * pour la phrase générale, jamais un nouveau seuil inventé ici ; complétée par les matières
     * réellement sous la moyenne de passage (10/20) ce mois-ci, nommées — §retour utilisateur réel :
     * "chaque fois c'est la même appréciation sur tous les bulletins... c'est toi qui dois fournir
     * une appréciation réelle" (la phrase générale seule, identique pour toute une tranche de moyenne,
     * ne dit rien de spécifique à CET élève). Les plus faibles d'abord, au maximum 3 citées (au-delà,
     * la liste devient contre-productive à lire pour un parent).
     */
    private String autoAppreciation(BigDecimal overallAverage, List<MonthlyReportCardLine> lines) {
        if (overallAverage == null) return null;
        String base = switch (GradingScale.defaults().honorFor(overallAverage)) {
            case "Très Bien" -> "Excellent travail ce mois-ci — continuez ainsi.";
            case "Bien" -> "Bon travail, résultats satisfaisants.";
            case "Assez Bien" -> "Résultats corrects ; des efforts supplémentaires sont encouragés.";
            case "Passable" -> "Résultats justes ; des révisions sont recommandées.";
            default -> "Résultats insuffisants ; des révisions sont nécessaires.";
        };

        List<MonthlyReportCardLine> weak = (lines == null ? List.<MonthlyReportCardLine>of() : lines).stream()
                .filter(l -> l.getSubjectAverage() != null && l.getCoefficient() != null && l.getCoefficient().signum() > 0)
                .filter(l -> l.getSubjectAverage().divide(l.getCoefficient(), SCALE, RoundingMode.HALF_UP).compareTo(BigDecimal.TEN) < 0)
                .sorted(java.util.Comparator.comparing(l -> l.getSubjectAverage().divide(l.getCoefficient(), SCALE, RoundingMode.HALF_UP)))
                .toList();
        if (weak.isEmpty()) return base;

        Map<Long, String> labels = academicsDataProvider.subjectLabels(
                weak.stream().map(MonthlyReportCardLine::getSubjectId).collect(java.util.stream.Collectors.toSet()));
        String names = weak.stream().limit(3)
                .map(l -> labels.getOrDefault(l.getSubjectId(), "Matière #" + l.getSubjectId()))
                .collect(java.util.stream.Collectors.joining(", "));
        return base + " Doit s'améliorer en priorité en " + names + ".";
    }

    /** Classement du mois, parmi les élèves de la classe ayant un bulletin mensuel ce mois-ci —
     * même règle d'ex æquo que le bulletin officiel, voir {@link RankingUtil}. */
    private void updateRanks(List<MonthlyReportCard> cards) {
        if (cards.isEmpty()) return;
        int classSize = cards.size();
        for (RankingUtil.Ranked<MonthlyReportCard> entry : RankingUtil.rank(cards, MonthlyReportCard::getOverallAverage)) {
            MonthlyReportCard card = entry.item();
            card.setRank(entry.rank());
            card.setClassSize(classSize);
            monthlyReportCardRepository.save(card);
        }
    }

    /** Remplace le bulletin mensuel existant pour ce (élève, classe, mois) s'il y en a un, en
     * réutilisant sa ligne (UPDATE) plutôt que supprimer puis réinsérer — sinon l'ordre de flush par
     * défaut d'Hibernate (INSERT avant DELETE) viole la contrainte unique (student_id, class_id,
     * year_month) : bug réel rencontré en test, la 1ère régénération d'un mois déjà généré échouait
     * systématiquement en 409. L'appréciation manuelle du censeur ({@code comment}) est reportée sur
     * la ligne réutilisée : une régénération (ex. après correction d'une note) ne doit jamais
     * effacer ce qu'il a écrit. */
    private MonthlyReportCard persistWithLines(MonthlyReportCard card, List<MonthlyReportCardLine> lines) {
        monthlyReportCardRepository.findByStudentIdAndClassIdAndYearMonth(card.getStudentId(), card.getClassId(), card.getYearMonth())
                .ifPresent(existing -> {
                    card.setId(existing.getId());
                    card.setComment(existing.getComment());
                    monthlyReportCardRepository.deleteLinesByMonthlyReportCardId(existing.getId());
                });
        MonthlyReportCard saved = monthlyReportCardRepository.save(card);
        for (MonthlyReportCardLine line : lines) {
            line.setMonthlyReportCardId(saved.getId());
            monthlyReportCardRepository.saveLine(line);
        }
        return saved;
    }

    private List<Assessment> monthlyAssessments(Long classId, YearMonth month) {
        return assessmentRepository.findByClassId(classId).stream()
                .filter(a -> a.getType() == AssessmentType.MONTHLY && a.getDate() != null
                        && YearMonth.from(a.getDate()).equals(month))
                .toList();
    }

    private CycleGroup resolveCycleGroup(Long classId) {
        if (classId == null) return CycleGroup.SECONDAIRE;
        return academicsDataProvider.findClass(classId)
                .map(c -> CycleGroup.fromSchoolCycle(c.schoolCycle()))
                .orElse(CycleGroup.SECONDAIRE);
    }

    @Transactional(readOnly = true)
    public List<MonthlyReportCard> findByClass(Long classId, YearMonth month) {
        return monthlyReportCardRepository.findByClassIdAndYearMonth(classId, month);
    }

    @Transactional(readOnly = true)
    public Optional<MonthlyReportCard> findById(Long id) {
        return monthlyReportCardRepository.findById(id);
    }

    @Transactional(readOnly = true)
    public List<MonthlyReportCardLine> findLines(Long id) {
        return monthlyReportCardRepository.findLines(id);
    }

    /** Appréciation manuelle du censeur — jamais écrasée par une régénération ultérieure
     * ({@link #persistWithLines}). */
    public MonthlyReportCard setComment(Long id, String comment) {
        MonthlyReportCard card = monthlyReportCardRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("MonthlyReportCard", id));
        card.setComment(comment);
        return monthlyReportCardRepository.save(card);
    }

    @Transactional(readOnly = true)
    public byte[] pdfBytes(Long id) {
        MonthlyReportCard card = monthlyReportCardRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("MonthlyReportCard", id));
        List<MonthlyReportCardLine> lines = monthlyReportCardRepository.findLines(id);

        StudentPublicInfo student = studentDataProvider.findStudent(card.getStudentId()).orElse(null);
        String studentName = student == null ? "Élève #" + card.getStudentId()
                : ((student.firstName() == null ? "" : student.firstName()) + " "
                + (student.lastName() == null ? "" : student.lastName())).trim();
        String className = academicsDataProvider.findClass(card.getClassId()).map(c -> c.label()).orElse(null);

        Map<Long, String> subjectLabels = academicsDataProvider.subjectLabels(
                lines.stream().map(MonthlyReportCardLine::getSubjectId).collect(Collectors.toSet()));

        List<Line> pdfLines = lines.stream()
                .map(l -> new Line(subjectLabels.getOrDefault(l.getSubjectId(), "Matière #" + l.getSubjectId()),
                        l.getSubjectAverage(), l.getCoefficient(), l.getTeacherName()))
                .toList();

        MonthlyReportCardDocument doc = new MonthlyReportCardDocument(
                card.getTenantId(), studentName, student != null ? student.studentNumber() : null,
                className, monthLabel(card.getYearMonth()), card.getOverallAverage(),
                card.getRank(), card.getClassSize(), pdfLines,
                card.getAutoAppreciation(), card.getComment(), student != null ? student.photo() : null);

        return pdfGenerator.generate(doc);
    }

    private static String monthLabel(YearMonth ym) {
        if (ym == null) return null;
        return MONTHS_FR[ym.getMonthValue() - 1] + " " + ym.getYear();
    }

    /** Centralisateur de classe pour un mois (§censeur) : (ré)génère d'abord les bulletins
     * individuels de la classe pour ce mois ({@link #generateForClass}) à partir des notes
     * actuellement saisies, puis met en forme le résultat "classe entière" — §retour utilisateur :
     * "dès que les notes sont saisies, le centralisateur doit commencer à faire le calcul, même
     * avant de générer les bulletins" — l'utilisateur ne doit plus avoir à cliquer sur "Générer pour
     * la classe" séparément avant d'ouvrir le centralisateur ; les bulletins individuels restent un
     * sous-produit de ce même calcul, pas un préalable manuel. */
    @Transactional
    public byte[] classCentralizerPdf(Long classId, YearMonth month) {
        generateForClass(classId, month);
        List<MonthlyReportCard> cards = monthlyReportCardRepository.findByClassIdAndYearMonth(classId, month);

        // Les notes de chaque carte sont chargées une seule fois ici — réutilisées à la fois pour
        // déterminer les matières/coefficients réellement utilisés (§retour utilisateur : "le
        // centralisateur doit récupérer les matières avec leur coefficients, dans lesquelles l'élève
        // a été évalué", jamais une relecture de la config classe/matière qui peut avoir changé ou
        // être incomplète depuis la génération) et pour construire chaque ligne élève ci-dessous.
        Map<Long, List<MonthlyReportCardLine>> linesByCard = cards.stream()
                .collect(Collectors.toMap(MonthlyReportCard::getId,
                        c -> monthlyReportCardRepository.findLines(c.getId())));

        Map<Long, BigDecimal> coefBySubject = new java.util.LinkedHashMap<>();
        for (List<MonthlyReportCardLine> lines : linesByCard.values()) {
            for (MonthlyReportCardLine line : lines) {
                coefBySubject.putIfAbsent(line.getSubjectId(), line.getCoefficient());
            }
        }
        Map<Long, String> subjectLabels = academicsDataProvider.subjectLabels(coefBySubject.keySet());
        List<SubjectColumn> subjects = coefBySubject.entrySet().stream()
                .map(e -> new SubjectColumn(e.getKey(), subjectLabels.getOrDefault(e.getKey(), "Matière " + e.getKey()), e.getValue()))
                .toList();

        String levelLabel = academicsDataProvider.findClass(classId).map(c -> c.levelLabel()).orElse(null);
        String className = academicsDataProvider.findClass(classId)
                .map(c -> c.levelLabel() != null && !c.levelLabel().isBlank() ? c.label() + " (" + c.levelLabel() + ")" : c.label())
                .orElse(null);

        // §retour fondateur ("Le Principal") : le centralisateur (mensuel comme semestriel/annuel,
        // voir ReportCardService#classCentralizerPdf) classe désormais par ordre ALPHABÉTIQUE, plus
        // par ordre de mérite — le rang par mérite reste affiché dans sa propre colonne (inchangé),
        // seul l'ORDRE DES LIGNES change. Le classement par mérite reste disponible à part, sur la
        // nouvelle "fiche de résultat" du mois (voir #classResultSheetPdf).
        List<MonthlyStudentBlock> rows = cards.stream()
                .map(card -> toMonthlyStudentBlock(card, levelLabel, linesByCard.get(card.getId())))
                .sorted(java.util.Comparator.comparing(MonthlyStudentBlock::studentName,
                        java.util.Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList();

        Long tenantId = cards.stream().map(MonthlyReportCard::getTenantId)
                .filter(java.util.Objects::nonNull).findFirst().orElseGet(TenantContext::get);
        String schoolYear = tenantId == null ? null : academicsDataProvider.currentAcademicYearLabel(tenantId).orElse(null);

        return centralizerGenerator.generate(new MonthlyCentralizer(
                tenantId, className, levelLabel, schoolYear, monthLabel(month), subjects, rows));
    }

    /** Fiche de résultat de classe pour un mois (§retour fondateur, "Le Principal") : N°, Matricule,
     * Prénoms et Nom, Moyenne, Rang — classée par ordre de MÉRITE, contrairement au centralisateur
     * (désormais alphabétique, voir {@link #classCentralizerPdf}). (Ré)génère d'abord les bulletins
     * de la classe comme le centralisateur, pour les mêmes raisons (notes à jour sans préalable
     * manuel). */
    @Transactional
    public byte[] classResultSheetPdf(Long classId, YearMonth month) {
        generateForClass(classId, month);
        List<MonthlyReportCard> cards = monthlyReportCardRepository.findByClassIdAndYearMonth(classId, month);

        List<Long> studentIds = cards.stream().map(MonthlyReportCard::getStudentId).toList();
        Map<Long, StudentPublicInfo> studentById = studentIds.stream()
                .map(id -> studentDataProvider.findStudent(id).orElse(null))
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toMap(StudentPublicInfo::id, s -> s, (a, b) -> a));

        List<gn.lacaeducation.grading.application.port.out.ClassResultSheetPdfGenerator.ResultRow> rows = cards.stream()
                .map(card -> {
                    StudentPublicInfo student = studentById.get(card.getStudentId());
                    String fullName = student == null ? "Élève #" + card.getStudentId()
                            : (safeUpper(student.lastName()) + " " + safe(student.firstName())).trim();
                    return new gn.lacaeducation.grading.application.port.out.ClassResultSheetPdfGenerator.ResultRow(
                            student != null ? student.studentNumber() : null, fullName,
                            card.getOverallAverage(), card.getRank());
                })
                .sorted(java.util.Comparator.comparing((gn.lacaeducation.grading.application.port.out.ClassResultSheetPdfGenerator.ResultRow r) ->
                        r.rank() == null ? Integer.MAX_VALUE : r.rank()))
                .toList();

        String className = academicsDataProvider.findClass(classId)
                .map(c -> c.levelLabel() != null && !c.levelLabel().isBlank() ? c.label() + " (" + c.levelLabel() + ")" : c.label())
                .orElse(null);
        String levelLabel = academicsDataProvider.findClass(classId).map(c -> c.levelLabel()).orElse(null);
        Long tenantId = cards.stream().map(MonthlyReportCard::getTenantId)
                .filter(java.util.Objects::nonNull).findFirst().orElseGet(TenantContext::get);
        String schoolYear = tenantId == null ? null : academicsDataProvider.currentAcademicYearLabel(tenantId).orElse(null);

        return resultSheetGenerator.generate(new gn.lacaeducation.grading.application.port.out.ClassResultSheetPdfGenerator.ClassResultSheet(
                tenantId, className, levelLabel, schoolYear, monthLabel(month), rows));
    }

    /** "Planche" de bulletins mensuels (§retour utilisateur : "donner la possibilité d'imprimer les
     * bulletins mensuels... aussi en planche") : tous les bulletins déjà générés d'une classe pour un
     * mois, concaténés en un seul PDF (triés par rang, comme le centralisateur) pour une impression
     * groupée en une fois au lieu d'un téléchargement par élève. Réutilise {@link #pdfBytes} tel quel
     * pour chaque élève — même rendu que le bulletin individuel, jamais un second gabarit à part. */
    @Transactional(readOnly = true)
    public byte[] classBulletinsBulkPdf(Long classId, YearMonth month) {
        List<byte[]> pdfs = monthlyReportCardRepository.findByClassIdAndYearMonth(classId, month).stream()
                .sorted(java.util.Comparator.comparing((MonthlyReportCard c) -> c.getRank() == null ? Integer.MAX_VALUE : c.getRank()))
                .map(c -> pdfBytes(c.getId()))
                .toList();
        return pdfMerger.merge(pdfs);
    }

    private MonthlyStudentBlock toMonthlyStudentBlock(MonthlyReportCard card, String levelLabel, List<MonthlyReportCardLine> lines) {
        StudentPublicInfo student = studentDataProvider.findStudent(card.getStudentId()).orElse(null);
        String fullName = student == null ? "Élève #" + card.getStudentId()
                : (safeUpper(student.lastName()) + " " + safe(student.firstName())).trim();

        // La moyenne affichée par matière est la note normalisée sur /20 (moyenne ÷ coefficient) —
        // même calcul que le bulletin individuel (OpenPdfMonthlyReportCardGenerator#normalized) :
        // subjectAverage est déjà pondérée par le coefficient en interne (voir generateForStudent),
        // jamais affichée telle quelle sous peine de montrer une note "gonflée" par le coefficient.
        Map<Long, BigDecimal> averageBySubject = new java.util.LinkedHashMap<>();
        BigDecimal totalPoints = BigDecimal.ZERO;
        for (MonthlyReportCardLine line : lines != null ? lines : List.<MonthlyReportCardLine>of()) {
            if (line.getSubjectAverage() == null) continue;
            BigDecimal coef = line.getCoefficient();
            BigDecimal normalized = coef == null || coef.signum() <= 0
                    ? line.getSubjectAverage()
                    : line.getSubjectAverage().divide(coef, 2, java.math.RoundingMode.HALF_UP);
            averageBySubject.put(line.getSubjectId(), normalized);
            // subjectAverage est déjà pondérée par le coefficient (voir generateForStudent) — somme
            // directement, jamais la valeur normalisée ci-dessus.
            totalPoints = totalPoints.add(line.getSubjectAverage());
        }

        return new MonthlyStudentBlock(card.getStudentId(), student != null ? student.studentNumber() : null,
                fullName, levelLabel, averageBySubject, totalPoints, card.getOverallAverage(), card.getRank());
    }

    private static String safe(String s) { return s == null ? "" : s; }

    private static String safeUpper(String s) { return s == null ? "" : s.toUpperCase(Locale.FRENCH); }
}
