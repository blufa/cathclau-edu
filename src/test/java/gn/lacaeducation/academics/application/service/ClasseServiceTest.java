package gn.lacaeducation.academics.application.service;

import gn.lacaeducation.academics.application.port.in.GererClasseUseCase.CreateClassCommand;
import gn.lacaeducation.academics.application.port.out.AnneeScolaireRepository;
import gn.lacaeducation.academics.application.port.out.ClasseRepository;
import gn.lacaeducation.academics.application.port.out.EmploiDuTempsRepository;
import gn.lacaeducation.academics.application.port.out.EnrollmentQueryPort;
import gn.lacaeducation.academics.domain.AnneeScolaire;
import gn.lacaeducation.academics.domain.Classe;
import gn.lacaeducation.academics.domain.ClasseMatiere;
import gn.lacaeducation.academics.domain.EmploiDuTemps;
import gn.lacaeducation.academics.application.port.out.ReferentielRepository;
import gn.lacaeducation.academics.domain.Matiere;
import gn.lacaeducation.academics.domain.Niveau;
import gn.lacaeducation.academics.domain.valueobject.Grade;
import gn.lacaeducation.academics.domain.valueobject.SchoolCycle;
import gn.lacaeducation.academics.domain.valueobject.StatutAnneeScolaire;
import gn.lacaeducation.common.BusinessRuleException;
import gn.lacaeducation.platform.TenantEstablishmentTypeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ClasseServiceTest {

    @Mock ClasseRepository classeRepository;
    @Mock EnrollmentQueryPort enrollmentQueryPort;
    @Mock AnneeScolaireRepository anneeRepository;
    @Mock ReferentielRepository referentielRepository;
    @Mock TenantEstablishmentTypeService establishmentTypeService;
    @Mock EmploiDuTempsRepository emploiDuTempsRepository;
    @InjectMocks ClasseService service;

    private CreateClassCommand cmd(Long yearId) {
        return new CreateClassCommand(10L, 1L, yearId, 2L, 3L, "6e A", 40, null, null, null);
    }

    @Test
    void create_onClosedYear_throws() {
        when(anneeRepository.findById(5L)).thenReturn(Optional.of(
                AnneeScolaire.builder().id(5L).status(StatutAnneeScolaire.CLOTUREE).build()));

        assertThatThrownBy(() -> service.create(cmd(5L)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("read-only");
        verify(classeRepository, never()).save(any());
    }

    @Test
    void create_onActiveYear_persists() {
        when(anneeRepository.findById(5L)).thenReturn(Optional.of(
                AnneeScolaire.builder().id(5L).status(StatutAnneeScolaire.EN_COURS).build()));
        when(establishmentTypeService.findEstablishmentTypeNames(10L)).thenReturn(Set.of());
        when(classeRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        Classe result = service.create(cmd(5L));

        verify(classeRepository).save(any(Classe.class));
        assertThat(result.getHeadcount()).isZero();
    }

    @Test
    void create_levelCycleNotAllowedForEstablishmentType_throws() {
        when(anneeRepository.findById(5L)).thenReturn(Optional.of(
                AnneeScolaire.builder().id(5L).status(StatutAnneeScolaire.EN_COURS).build()));
        when(establishmentTypeService.findEstablishmentTypeNames(10L)).thenReturn(Set.of("PRIMAIRE"));
        when(referentielRepository.findLevelById(1L)).thenReturn(Optional.of(
                Niveau.builder().id(1L).label("Terminale").cycle(SchoolCycle.LYCEE).build()));

        assertThatThrownBy(() -> service.create(cmd(5L)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("LYCEE");
        verify(classeRepository, never()).save(any());
    }

    @Test
    void create_allowsAnyLevel_whenTenantHasNoEstablishmentTypeConfigured() {
        when(anneeRepository.findById(5L)).thenReturn(Optional.of(
                AnneeScolaire.builder().id(5L).status(StatutAnneeScolaire.EN_COURS).build()));
        lenient().when(establishmentTypeService.findEstablishmentTypeNames(10L)).thenReturn(Set.of());
        when(classeRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        Classe result = service.create(cmd(5L));

        assertThat(result).isNotNull();
    }

    // ── delete (§retour utilisateur : "j'affecte un enseignant à une classe, puis je reviens la
    // supprimer, conflit de données") ──────────────────────────────────────────────────────────────

    @Test
    void delete_classWithActiveEnrollment_throwsAndNeverDeletes() {
        // PENDING compte aussi (pas seulement VALIDATED) : un élève pas encore validé par le
        // secrétariat est un vrai élève, pas une fiche fantôme qu'on peut perdre en silence.
        when(enrollmentQueryPort.countActiveByClassId(6L)).thenReturn(2L);

        assertThatThrownBy(() -> service.delete(6L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("2 élève");
        verify(classeRepository, never()).deleteById(any());
    }

    @Test
    void delete_noEnrollments_purgesSubjectAssignmentsAndScheduleBeforeDeleting() {
        when(enrollmentQueryPort.countActiveByClassId(6L)).thenReturn(0L);
        when(classeRepository.findSubjectsByClassId(6L)).thenReturn(java.util.List.of(
                ClasseMatiere.builder().id(101L).schoolClassId(6L).build(),
                ClasseMatiere.builder().id(102L).schoolClassId(6L).build()));
        when(emploiDuTempsRepository.findByClassId(6L)).thenReturn(java.util.List.of(
                EmploiDuTemps.builder().id(201L).schoolClassId(6L).build()));

        service.delete(6L);

        verify(classeRepository).deleteClassSubjectById(101L);
        verify(classeRepository).deleteClassSubjectById(102L);
        verify(emploiDuTempsRepository).deleteById(201L);
        verify(classeRepository).deleteById(6L);
    }

    @Test
    void assignFrancais_college_createsAndAssignsDicteeAndRedactionWithOfficialCoefficients() {
        Classe classe = Classe.builder().id(7L).tenantId(10L).grade(Grade.SEPTIEME).build();
        when(classeRepository.findById(7L)).thenReturn(Optional.of(classe));
        when(referentielRepository.findSubjectsByTenantId(10L)).thenReturn(java.util.List.of());
        when(referentielRepository.saveSubject(any())).thenAnswer(i -> {
            Matiere m = i.getArgument(0);
            m.setId(m.getLabel().contains("Dictée") ? 201L : 202L);
            return m;
        });
        when(classeRepository.findSubjectsByClassId(7L)).thenReturn(java.util.List.of());
        when(classeRepository.saveClassSubject(any())).thenAnswer(i -> i.getArgument(0));

        var result = service.assignFrancais(7L, 5L, null, null);

        assertThat(result).hasSize(2);
        assertThat(result).extracting(ClasseMatiere::getSubjectId).containsExactlyInAnyOrder(201L, 202L);
        assertThat(result).extracting(ClasseMatiere::getCoefficient)
                .containsExactlyInAnyOrder(new java.math.BigDecimal("2"), new java.math.BigDecimal("1"));
        org.mockito.ArgumentCaptor<Matiere> captor = org.mockito.ArgumentCaptor.forClass(Matiere.class);
        verify(referentielRepository, org.mockito.Mockito.times(2)).saveSubject(captor.capture());
        assertThat(captor.getAllValues()).extracting(Matiere::getLabel)
                .containsExactlyInAnyOrder("Français (Dictée - Questions)", "Français (Rédaction)");
    }

    @Test
    void assignFrancais_lycee_assignsSingleFrancaisWithSerieCoefficient() {
        Classe classe = Classe.builder().id(8L).tenantId(10L).grade(Grade.TERMINALE).serie("LITTERAIRE").build();
        when(classeRepository.findById(8L)).thenReturn(Optional.of(classe));
        when(referentielRepository.findSubjectsByTenantId(10L)).thenReturn(java.util.List.of());
        when(referentielRepository.saveSubject(any())).thenAnswer(i -> { Matiere m = i.getArgument(0); m.setId(300L); return m; });
        when(classeRepository.findSubjectsByClassId(8L)).thenReturn(java.util.List.of());
        when(classeRepository.saveClassSubject(any())).thenAnswer(i -> i.getArgument(0));

        var result = service.assignFrancais(8L, 5L, null, null);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getSubjectId()).isEqualTo(300L);
        assertThat(result.get(0).getCoefficient()).isEqualByComparingTo("4");
        org.mockito.ArgumentCaptor<Matiere> captor = org.mockito.ArgumentCaptor.forClass(Matiere.class);
        verify(referentielRepository).saveSubject(captor.capture());
        assertThat(captor.getValue().getLabel()).isEqualTo("Français");
    }

    @Test
    void assignFrancais_classeSansGradeMaisAvecNiveauCollege_splitQuandMeme() {
        // §retour utilisateur : "j'ai affecté Français en 9ème année ça n'a pas créé les deux
        // matières" — classe en nomenclature libre (grade non renseigné), mais le Niveau associé a
        // bien un cycle Collège : doit quand même déclencher le split, pas le repli générique.
        Classe classe = Classe.builder().id(11L).tenantId(10L).grade(null).levelId(99L).build();
        when(classeRepository.findById(11L)).thenReturn(Optional.of(classe));
        when(referentielRepository.findLevelById(99L)).thenReturn(Optional.of(
                Niveau.builder().id(99L).label("Secondaire").cycle(SchoolCycle.COLLEGE).build()));
        when(referentielRepository.findSubjectsByTenantId(10L)).thenReturn(java.util.List.of());
        when(referentielRepository.saveSubject(any())).thenAnswer(i -> {
            Matiere m = i.getArgument(0);
            m.setId(m.getLabel().contains("Dictée") ? 501L : 502L);
            return m;
        });
        when(classeRepository.findSubjectsByClassId(11L)).thenReturn(java.util.List.of());
        when(classeRepository.saveClassSubject(any())).thenAnswer(i -> i.getArgument(0));

        var result = service.assignFrancais(11L, 5L, null, null);

        assertThat(result).hasSize(2);
        assertThat(result).extracting(ClasseMatiere::getCoefficient)
                .containsExactlyInAnyOrder(new java.math.BigDecimal("2"), new java.math.BigDecimal("1"));
    }

    @Test
    void assignFrancais_matiereDejaDansLeCatalogue_jamaisRecreeeNiDupliquee() {
        Classe classe = Classe.builder().id(9L).tenantId(10L).grade(Grade.SEPTIEME).build();
        when(classeRepository.findById(9L)).thenReturn(Optional.of(classe));
        when(referentielRepository.findSubjectsByTenantId(10L)).thenReturn(java.util.List.of(
                Matiere.builder().id(400L).tenantId(10L).label("Français (Dictée - Questions)")
                        .coefficient(java.math.BigDecimal.valueOf(2)).cycle(SchoolCycle.COLLEGE).build(),
                Matiere.builder().id(401L).tenantId(10L).label("Français (Rédaction)")
                        .coefficient(java.math.BigDecimal.ONE).cycle(SchoolCycle.COLLEGE).build()));
        when(classeRepository.findSubjectsByClassId(9L)).thenReturn(java.util.List.of());
        when(classeRepository.saveClassSubject(any())).thenAnswer(i -> i.getArgument(0));

        var result = service.assignFrancais(9L, 5L, null, null);

        assertThat(result).extracting(ClasseMatiere::getSubjectId).containsExactlyInAnyOrder(400L, 401L);
        verify(referentielRepository, never()).saveSubject(any());
    }
}
