package gn.lacaeducation.academics.application.service;

import gn.lacaeducation.academics.application.port.out.ReferentielRepository;
import gn.lacaeducation.academics.domain.Matiere;
import gn.lacaeducation.academics.domain.referentiel.MatiereModele;
import gn.lacaeducation.academics.domain.valueobject.SchoolCycle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReferentielAcademicsServiceTest {

    @Mock ReferentielRepository referentielRepository;
    @InjectMocks ReferentielAcademicsService service;

    @Test
    void catalogueMepua_college_returnsOfficialCoefficients() {
        List<MatiereModele> catalogue = service.catalogueMepua(SchoolCycle.COLLEGE, null);

        assertThat(catalogue)
                .extracting(MatiereModele::libelle, MatiereModele::coefficient)
                .contains(
                        org.assertj.core.groups.Tuple.tuple("Mathématiques", BigDecimal.valueOf(4)),
                        org.assertj.core.groups.Tuple.tuple("Anglais", BigDecimal.valueOf(2)),
                        org.assertj.core.groups.Tuple.tuple("Histoire", BigDecimal.valueOf(1))
                );
    }

    @Test
    void catalogueMepua_lycee_variesCoefficientBySerie() {
        BigDecimal mathScientifique = service.catalogueMepua(SchoolCycle.LYCEE, "SCIENTIFIQUE").stream()
                .filter(m -> m.libelle().equals("Mathématiques")).findFirst().orElseThrow().coefficient();
        BigDecimal mathLitteraire = service.catalogueMepua(SchoolCycle.LYCEE, "LITTERAIRE").stream()
                .filter(m -> m.libelle().equals("Mathématiques")).findFirst().orElseThrow().coefficient();

        assertThat(mathScientifique).isEqualByComparingTo("4");
        assertThat(mathLitteraire).isEqualByComparingTo("1");
    }

    @Test
    void catalogueMepua_lyceeWithoutSerie_isEmpty() {
        assertThat(service.catalogueMepua(SchoolCycle.LYCEE, null)).isEmpty();
    }

    @Test
    void importerMatieresMepua_skipsSubjectsAlreadyPresentForTheSameCycle() {
        when(referentielRepository.findSubjectsByTenantId(10L)).thenReturn(
                List.of(Matiere.builder().id(1L).tenantId(10L).label("Mathématiques")
                        .coefficient(BigDecimal.ONE).cycle(SchoolCycle.COLLEGE).build())
        );
        when(referentielRepository.saveSubject(any())).thenAnswer(i -> i.getArgument(0));

        List<Matiere> created = service.importerMatieresMepua(10L, SchoolCycle.COLLEGE, null);

        assertThat(created).extracting(Matiere::getLabel).doesNotContain("Mathématiques");
        assertThat(created).hasSize(10); // 11 matières du catalogue Collège (Physique/Chimie séparées) - 1 déjà existante
    }

    @Test
    void importerMatieresMepua_sameLabelDifferentCycle_jamaisIgnoree() {
        // §retour utilisateur : "il faut catégoriser les matières par cycles, parce qu'elles n'ont
        // pas le même coef" — "Mathématiques" déjà présente au Collège (coef 4) ne doit jamais
        // bloquer son import pour le Lycée Littéraire (coef 1 officiel), coefficient différent.
        when(referentielRepository.findSubjectsByTenantId(10L)).thenReturn(
                List.of(Matiere.builder().id(1L).tenantId(10L).label("Mathématiques")
                        .coefficient(BigDecimal.valueOf(4)).cycle(SchoolCycle.COLLEGE).build())
        );
        when(referentielRepository.saveSubject(any())).thenAnswer(i -> i.getArgument(0));

        List<Matiere> created = service.importerMatieresMepua(10L, SchoolCycle.LYCEE, "LITTERAIRE");

        Matiere maths = created.stream().filter(m -> m.getLabel().equals("Mathématiques")).findFirst().orElseThrow();
        assertThat(maths.getCoefficient()).isEqualByComparingTo("1");
        assertThat(maths.getCycle()).isEqualTo(SchoolCycle.LYCEE);
    }

    @Test
    void importerMatieresMepua_unknownCycleOrSerie_createsNothing() {
        List<Matiere> created = service.importerMatieresMepua(10L, SchoolCycle.LYCEE, "INCONNU");

        assertThat(created).isEmpty();
        verify(referentielRepository, never()).saveSubject(any());
    }
}
