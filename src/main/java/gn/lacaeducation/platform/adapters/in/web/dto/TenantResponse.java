package gn.lacaeducation.platform.adapters.in.web.dto;

import gn.lacaeducation.platform.domain.EstablishmentType;
import gn.lacaeducation.platform.domain.Tenant;
import gn.lacaeducation.platform.domain.TenantStatus;

import java.time.LocalDateTime;
import java.util.Set;

public record TenantResponse(
    Long id,
    String schoolName,
    String slug,
    String email,
    String phone,
    /** Second school phone number (optional) — see {@code Tenant#phone2}. */
    String phone2,
    String logo,
    String brandColor,
    String address,
    String city,
    String country,
    String website,
    String director,
    /** Titre de signature des documents pédagogiques ; vide/null = "Principal". Voir
     * {@code Tenant#directorTitle}. */
    String directorTitle,
    /** Numéro dédié aux alertes automatiques (fondateur) ; null = alertes envoyées aux comptes
     * SCHOOL_ADMIN (comportement historique). Voir {@code Tenant#founderPhone}. */
    String founderPhone,
    String accreditationNumber,
    String openingAuthorization,
    String motto,
    String slogan,
    String ire,
    String dpeLabel,
    String sousPrefectureLabel,
    String payoutMerchantNumber,
    String payoutOperator,
    String payoutAccountName,
    Set<EstablishmentType> establishmentTypes,
    TenantStatus status,
    LocalDateTime trialEndsAt,
    LocalDateTime activatedAt,
    LocalDateTime createdAt,
    /** Mot de passe temporaire généré, renvoyé une seule fois à la création ; null sinon. */
    String temporaryPassword,
    /** Préfecture/commune (DPE/DCE) de rattachement ; null si hors périmètre DPE. */
    Long prefectureId,
    /** Format du matricule (jetons {PREFIXE}/{ANNEE}/{NUM}) ; null = format par défaut. */
    String matriculeFormat,
    /** Nombre de chiffres du numéro séquentiel du matricule ; null = 5 par défaut. */
    Integer matriculeDigits,
    /** Alerte SMS au personnel (fondateur + encaisseur) à chaque paiement reçu, en plus du parent —
     * réglable uniquement par le SUPER_ADMIN (voir TenantController#setNotifyStaffOnPayment), jamais
     * via {@link #from}/UpdateTenantRequest. Désactivé par défaut. */
    boolean notifyStaffOnPayment,
    /** Une seule note par interrogation (pas de case Orale/Écrite) — réglable uniquement par le
     * SUPER_ADMIN (voir TenantController#setSingleGradeEntry). Désactivé par défaut. Voir
     * {@code Tenant#singleGradeEntry}. */
    boolean singleGradeEntry,
    /** École publique, sans scolarité payante — réglable uniquement par le SUPER_ADMIN (voir
     * TenantController#setPublicSchool). Désactivé par défaut. Voir {@code Tenant#publicSchool}. */
    boolean publicSchool,
    /** §censeur, école visitée : une seule évaluation mensuelle par matière compte comme moyenne de
     * cours du mois dans le calcul semestriel — réglable par l'école elle-même via
     * {@code SchoolProfileController}, contrairement à {@code notifyStaffOnPayment}. Désactivé par
     * défaut. Voir {@code Tenant#monthlyCountsAsCours}. */
    boolean monthlyCountsAsCours
) {
    public static TenantResponse from(Tenant tenant) {
        return from(tenant, null);
    }

    public static TenantResponse from(Tenant tenant, String temporaryPassword) {
        return new TenantResponse(
            tenant.getId(), tenant.getSchoolName(), tenant.getSlug(), tenant.getEmail(),
            tenant.getPhone(), tenant.getPhone2(), tenant.getLogo(), tenant.getBrandColor(), tenant.getAddress(), tenant.getCity(),
            tenant.getCountry(), tenant.getWebsite(), tenant.getDirector(), tenant.getDirectorTitle(), tenant.getFounderPhone(),
            tenant.getAccreditationNumber(), tenant.getOpeningAuthorization(),
            tenant.getMotto(), tenant.getSlogan(),
            tenant.getIre(), tenant.getDpeLabel(), tenant.getSousPrefectureLabel(),
            tenant.getPayoutMerchantNumber(), tenant.getPayoutOperator(), tenant.getPayoutAccountName(),
            tenant.getEstablishmentTypes(),
            tenant.getStatus(), tenant.getTrialEndsAt(), tenant.getActivatedAt(), tenant.getCreatedAt(),
            temporaryPassword, tenant.getPrefectureId(),
            tenant.getMatriculeFormat(), tenant.getMatriculeDigits(),
            tenant.isNotifyStaffOnPayment(), tenant.isSingleGradeEntry(), tenant.isPublicSchool(), tenant.isMonthlyCountsAsCours()
        );
    }
}
