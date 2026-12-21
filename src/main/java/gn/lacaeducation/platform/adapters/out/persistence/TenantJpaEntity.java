package gn.lacaeducation.platform.adapters.out.persistence;

import gn.lacaeducation.platform.domain.EstablishmentType;
import gn.lacaeducation.platform.domain.TenantStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.Set;

@Entity
@Table(name = "tenant")
@Getter
@Setter
@NoArgsConstructor
public class TenantJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "school_name", nullable = false)
    private String schoolName;

    @Column(nullable = false, unique = true)
    private String slug;

    private String logo;

    @Column(name = "brand_color")
    private String brandColor;

    private String address;
    private String city;
    private String country;
    private String phone;
    private String phone2;
    private String email;

    @Column(name = "website")
    private String website;

    private String director;

    /** Titre de signature des documents pédagogiques ("Principal" par défaut si vide) ; voir
     * {@code Tenant#directorTitle}. */
    @Column(name = "director_title")
    private String directorTitle;

    /** Numéro dédié aux alertes automatiques (fondateur) ; voir {@code Tenant#founderPhone}. */
    @Column(name = "founder_phone")
    private String founderPhone;

    /** Quand un paiement est encaissé, le parent reçoit toujours un SMS — ce champ contrôle en plus
     * l'alerte SCHOOL_ADMIN/DIRECTEUR (anti-fraude) ET celle à la personne qui a physiquement encaissé
     * (son propre numéro) ; voir {@code Tenant#notifyStaffOnPayment}. Réglable uniquement par le
     * SUPER_ADMIN (§retour comptable : désactivé par défaut, trop de SMS reçus par le personnel). */
    @Column(name = "notify_staff_on_payment", nullable = false)
    private boolean notifyStaffOnPayment;

    /** Une seule note par interrogation (pas de case Orale/Écrite) ; voir {@code Tenant#singleGradeEntry}.
     * Réglable uniquement par le SUPER_ADMIN. Désactivé par défaut. */
    @Column(name = "single_grade_entry", nullable = false)
    private boolean singleGradeEntry;

    /** École publique, sans scolarité payante ; voir {@code Tenant#publicSchool}. Réglable
     * uniquement par le SUPER_ADMIN. Désactivé par défaut. */
    @Column(name = "public_school", nullable = false)
    private boolean publicSchool;

    /** §censeur, école visitée : une seule évaluation mensuelle par matière compte directement comme
     * moyenne de cours du mois ; voir {@code Tenant#monthlyCountsAsCours}. Réglable par l'école
     * elle-même, désactivé par défaut. */
    @Column(name = "monthly_counts_as_cours", nullable = false)
    private boolean monthlyCountsAsCours;

    @Column(name = "accreditation_number")
    private String accreditationNumber;

    @Column(name = "opening_authorization")
    private String openingAuthorization;

    @Column(name = "motto")
    private String motto;

    @Column(name = "slogan")
    private String slogan;

    @Column(name = "ire")
    private String ire;

    @Column(name = "dpe_label")
    private String dpeLabel;

    @Column(name = "sous_prefecture_label")
    private String sousPrefectureLabel;

    /** Numéro marchand de reversement de l'école (Mobile Money) ; voir {@code Tenant#payoutMerchantNumber}. */
    @Column(name = "payout_merchant_number")
    private String payoutMerchantNumber;

    @Column(name = "payout_operator")
    private String payoutOperator;

    @Column(name = "payout_account_name")
    private String payoutAccountName;

    /** Un ou plusieurs types (primaire, collège, lycée…) stockés en CSV via le converter. */
    @Convert(converter = EstablishmentTypeSetConverter.class)
    @Column(name = "establishment_types")
    private Set<EstablishmentType> establishmentTypes = new LinkedHashSet<>();

    @Column(name = "current_academic_year")
    private String currentAcademicYear;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TenantStatus status;

    @Column(name = "requested_plan_code")
    private String requestedPlanCode;

    @Column(name = "trial_ends_at")
    private LocalDateTime trialEndsAt;

    @Column(name = "activated_at")
    private LocalDateTime activatedAt;

    @Column(name = "onboarded_at")
    private LocalDateTime onboardedAt;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "prefecture_id")
    private Long prefectureId;

    @Column(name = "matricule_format")
    private String matriculeFormat;

    @Column(name = "matricule_digits")
    private Integer matriculeDigits;
}
