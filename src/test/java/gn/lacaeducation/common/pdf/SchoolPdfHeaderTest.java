package gn.lacaeducation.common.pdf;

import com.lowagie.text.Image;
import gn.lacaeducation.common.TenantPublicInfo;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SchoolPdfHeaderTest {

    private TenantPublicInfo infoWithSchoolName(String schoolName) {
        return new TenantPublicInfo(1L, schoolName, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, false);
    }

    @Test
    void loadLogoOrPlaceholder_noLogoUrl_returnsDrawnPlaceholder_neverNull() {
        // §retour fondateur : "les écoles publiques n'ont pas de logo" — jamais un espace vide ni une
        // erreur, un rond avec le sigle de l'école généré localement (aucune requête réseau).
        Image placeholder = SchoolPdfHeader.loadLogoOrPlaceholder(infoWithSchoolName("Groupe Scolaire Al Taqwa"));

        assertThat(placeholder).isNotNull();
        assertThat(placeholder.getWidth()).isGreaterThan(0);
        assertThat(placeholder.getHeight()).isGreaterThan(0);
    }

    @Test
    void loadLogoOrPlaceholder_nullInfo_stillReturnsPlaceholder() {
        Image placeholder = SchoolPdfHeader.loadLogoOrPlaceholder(null);

        assertThat(placeholder).isNotNull();
    }
}
