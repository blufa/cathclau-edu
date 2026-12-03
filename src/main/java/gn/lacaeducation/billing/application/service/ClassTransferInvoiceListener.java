package gn.lacaeducation.billing.application.service;

import gn.lacaeducation.billing.application.event.ClassTransferCreditSurplusEvent;
import gn.lacaeducation.billing.application.port.in.ClassTransferRefundUseCase;
import gn.lacaeducation.billing.application.port.in.InvoiceUseCase;
import gn.lacaeducation.billing.application.port.in.InvoiceUseCase.CreateInvoiceCommand;
import gn.lacaeducation.billing.application.port.in.InvoiceUseCase.GenerateMonthlyCommand;
import gn.lacaeducation.billing.application.port.out.SchoolFeeRepository;
import gn.lacaeducation.billing.domain.FeeType;
import gn.lacaeducation.billing.domain.Invoice;
import gn.lacaeducation.billing.domain.InvoiceStatus;
import gn.lacaeducation.billing.domain.SchoolFee;
import gn.lacaeducation.students.application.event.EnrollmentClassChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Réconcilie la facturation quand un élève change de classe — que ce soit un transfert en cours
 * d'année sur une inscription VALIDÉE, ou la correction d'une classe mal saisie juste après une
 * inscription encore EN ATTENTE (§billing, retour comptable réel : corriger 6ème en 7ème juste après
 * coup régénérait les factures de mensualité de 7ème SANS annuler celles de 6ème — les deux jeux de
 * factures restaient actifs en même temps).
 *
 * <p>Mensualités (MENSUALITE, {@link #reconcileMonthly}) ET frais d'inscription (ENROLLMENT/
 * RE_ENROLLMENT, {@link #reconcileEnrollmentFee}) sont traités ici : annulés puis régénérés pour la
 * nouvelle classe, avec report en crédit de ce qui avait déjà été payé (§retour comptable réel : un
 * élève inscrit par erreur en 9ème, inscription + mensualité encaissées, doit finalement être en 7ème —
 * l'argent déjà réglé se reporte sur les nouvelles factures, visible via un badge "déjà réglés" côté
 * frontend, voir {@code InvoiceUseCase#applyCredit}). Ces deux frais partagent la même particularité :
 * générés automatiquement une seule fois par l'application elle-même (jamais un ajout libre du
 * comptable), donc aucun risque de duplication à reporter en les régénérant.
 *
 * <p>Les AUTRES frais de l'ancienne classe (examen, cantine, transport, autre…) ne sont volontairement
 * PAS touchés : une version antérieure les annulait automatiquement, mais sans jamais les régénérer
 * pour la nouvelle classe (laissé au comptable, via "Générer les factures") — en pratique une facture
 * annexe encore impayée disparaissait purement et simplement de "Factures à régler" au lieu d'y rester
 * (§retour comptable réel, transfert testé en conditions réelles). Le risque de duplication pour ces
 * frais annexes (ex. "Révision" générée deux fois, ajoutés librement par le comptable contrairement à
 * l'inscription) est un problème distinct, pas spécifique au transfert de classe — voir le ticket
 * correspondant.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClassTransferInvoiceListener {

    // Même préfixe que InvoiceService#applyEarlyPaymentDiscount / SchoolBillingStatsProviderAdapter
    // (pas de constante partagée dans ce codebase pour ce motif précis — dupliquée volontairement,
    // comme aux deux autres endroits). Sert à détecter si l'ancienne classe avait cette remise, pour
    // la reporter sur la nouvelle plutôt que de la perdre silencieusement.
    private static final String EARLY_PAYMENT_DISCOUNT_REASON_PREFIX = "Remise paiement anticipé : ";

    private final SchoolFeeRepository schoolFeeRepository;
    private final InvoiceUseCase invoiceUseCase;
    private final ApplicationEventPublisher eventPublisher;
    private final ClassTransferRefundUseCase classTransferRefundUseCase;

    @EventListener
    @Transactional
    public void onEnrollmentClassChanged(EnrollmentClassChangedEvent event) {
        reconcileMonthly(event);
        reconcileEnrollmentFee(event);
    }

    /**
     * Même principe que {@link #reconcileMonthly}, pour le frais ENROLLMENT/RE_ENROLLMENT cette fois
     * (§retour comptable réel : un élève inscrit par erreur en 9ème, frais d'inscription encaissé, doit
     * finalement être en 7ème — l'argent déjà réglé doit se reporter sur la nouvelle facture
     * d'inscription, pas rester bloqué sur une facture annulée de l'ancienne classe). Contrairement aux
     * AUTRES frais annexes (examen, cantine, transport, autre — volontairement non touchés, voir
     * {@link #reconcileMonthly} javadoc), l'inscription est de la même nature que la mensualité : un
     * frais obligatoire généré automatiquement une seule fois par inscription, jamais un frais annexe
     * ajouté librement par le comptable — aucun risque de duplication à gérer ici.
     */
    private void reconcileEnrollmentFee(EnrollmentClassChangedEvent event) {
        Map<Long, FeeType> oldFeeIdToType = java.util.stream.Stream.of(FeeType.ENROLLMENT, FeeType.RE_ENROLLMENT)
                .flatMap(t -> schoolFeeRepository.findByClassIdAndType(event.oldClassId(), t).stream()
                        .map(f -> Map.entry(f.getId(), t)))
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a));

        List<Invoice> oldInvoices = invoiceUseCase.findByStudentId(event.studentId()).stream()
                .filter(i -> i.getStatus() != InvoiceStatus.CANCELLED)
                .filter(i -> event.academicYearId() == null || event.academicYearId().equals(i.getAcademicYearId()))
                .filter(i -> i.getFeeId() != null && oldFeeIdToType.containsKey(i.getFeeId()))
                .toList();

        if (oldInvoices.isEmpty()) {
            log.info("Transfert de classe : aucune facture d'inscription à reporter pour l'élève id={} "
                    + "(ancienne classe id={})", event.studentId(), event.oldClassId());
            return;
        }

        BigDecimal credit = oldInvoices.stream()
                .map(Invoice::getPaidAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        oldInvoices.forEach(i -> invoiceUseCase.voidInvoice(i.getId()));
        log.info("Transfert de classe : {} facture(s) d'inscription annulée(s) pour l'élève id={}, crédit à reporter={}",
                oldInvoices.size(), event.studentId(), credit);

        // Même type de frais en priorité (Inscription -> Inscription, Réinscription -> Réinscription),
        // repli sur l'autre type seulement si la nouvelle classe n'a pas celui-ci de configuré — sinon
        // un crédit d'Inscription (souvent plus cher, premier élève inscrit) se retrouvait appliqué à
        // une Réinscription moins chère de la nouvelle classe, créant un "remboursement" fantôme même
        // quand les deux classes ont exactement le même tarif (§retour comptable réel : transfert
        // entre deux sections A/B d'un même niveau, tarifs identiques, "remboursement" de 10 000 GNF
        // signalé à chaque transfert).
        FeeType usedType = oldFeeIdToType.getOrDefault(oldInvoices.get(0).getFeeId(), FeeType.ENROLLMENT);
        FeeType fallbackType = usedType == FeeType.RE_ENROLLMENT ? FeeType.ENROLLMENT : FeeType.RE_ENROLLMENT;
        List<SchoolFee> newFees = schoolFeeRepository.findByClassIdAndType(event.newClassId(), usedType);
        if (newFees.isEmpty()) {
            newFees = schoolFeeRepository.findByClassIdAndType(event.newClassId(), fallbackType);
        }
        if (newFees.isEmpty()) {
            log.warn("Transfert de classe : aucun frais d'inscription configuré pour la nouvelle classe id={} ; "
                            + "crédit de {} non reporté pour l'élève id={} — à régulariser manuellement.",
                    event.newClassId(), credit, event.studentId());
            publishSurplus(oldInvoices.get(0).getTenantId(), event, credit);
            return;
        }

        BigDecimal remaining = credit;
        for (SchoolFee fee : newFees) {
            if (remaining.signum() <= 0) break;
            // Idempotence (même garde que EnrollmentInvoiceListener) : si une facture ACTIVE pour ce
            // frais existe déjà pour cet élève, on ne la recrée pas une deuxième fois — mais une
            // facture déjà ANNULÉE (ex. un transfert précédent vers CETTE MÊME classe, puis reparti
            // ailleurs, puis de retour ici) ne doit jamais bloquer la régénération, sans quoi le
            // crédit à reporter ne peut plus jamais s'appliquer (§retour comptable réel, transfert
            // A→B→A entre deux sections : "remboursement" fantôme à chaque retour).
            if (invoiceUseCase.existsActiveByStudentIdAndFeeId(event.studentId(), fee.getId())) continue;
            Invoice newInvoice = invoiceUseCase.create(new CreateInvoiceCommand(
                    fee.getTenantId(), event.studentId(), fee.getId(), null, fee.getAmount(), event.academicYearId()));
            if (newInvoice == null) {
                // Frais d'inscription de la nouvelle classe entièrement exonéré (§billing) : rien à
                // créditer ici, le crédit tente le frais suivant (ou finit en surplus ci-dessous).
                log.info("Transfert de classe : frais d'inscription id={} entièrement exonéré pour l'élève id={}, "
                        + "aucune facture à créditer.", fee.getId(), event.studentId());
                continue;
            }
            // Solde net (remise/exonération déjà appliquée par InvoiceUseCase#create), jamais le total
            // brut — même garde-fou que reconcileMonthly pour ne jamais reporter plus que le dû réel.
            BigDecimal toApply = remaining.min(newInvoice.getRemainingBalance());
            invoiceUseCase.applyCredit(newInvoice.getId(), toApply, "Transfert de classe");
            remaining = remaining.subtract(toApply);
        }
        if (remaining.signum() > 0) {
            log.warn("Transfert de classe : reliquat de crédit {} non affecté (frais d'inscription de la nouvelle "
                    + "classe insuffisant) pour l'élève id={} — à régulariser manuellement.", remaining, event.studentId());
            publishSurplus(newFees.get(0).getTenantId(), event, remaining);
        }
    }

    private void reconcileMonthly(EnrollmentClassChangedEvent event) {
        List<Long> oldMonthlyFeeIds = schoolFeeRepository.findByClassIdAndType(event.oldClassId(), FeeType.MONTHLY)
                .stream().map(SchoolFee::getId).toList();

        List<Invoice> oldInvoices = invoiceUseCase.findByStudentId(event.studentId()).stream()
                .filter(i -> i.getStatus() != InvoiceStatus.CANCELLED)
                .filter(i -> event.academicYearId() == null || event.academicYearId().equals(i.getAcademicYearId()))
                .filter(i -> i.getFeeId() != null && oldMonthlyFeeIds.contains(i.getFeeId()))
                .toList();

        BigDecimal credit = oldInvoices.stream()
                .map(Invoice::getPaidAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // §retour fondateur, incident réel en production : un élève transféré AVANT que les
        // mensualités de son ancienne classe aient jamais été générées (ex. transféré juste après son
        // inscription, avant que le comptable ait cliqué "Générer les mensualités") n'avait ALORS
        // RIEN à reporter — mais sortait auparavant en retour anticipé ici, SANS jamais générer non
        // plus les mensualités de la nouvelle classe : le parent se retrouvait sans aucune case à
        // cocher pour payer, les tranches n'existant simplement nulle part. Il faut désormais toujours
        // continuer vers la génération pour la nouvelle classe, crédit=0 ou pas.
        if (oldInvoices.isEmpty()) {
            log.info("Transfert de classe : aucune facture de mensualité à reporter pour l'élève id={} "
                    + "(ancienne classe id={}) — génération directe pour la nouvelle classe.",
                    event.studentId(), event.oldClassId());
        } else {
            oldInvoices.forEach(i -> invoiceUseCase.voidInvoice(i.getId()));
            log.info("Transfert de classe : {} facture(s) de mensualité annulée(s) pour l'élève id={}, crédit à reporter={}",
                    oldInvoices.size(), event.studentId(), credit);
        }

        List<SchoolFee> newFees = schoolFeeRepository.findByClassIdAndType(event.newClassId(), FeeType.MONTHLY);
        if (newFees.isEmpty()) {
            if (credit.signum() > 0) {
                log.warn("Transfert de classe : aucun frais MENSUALITE configuré pour la nouvelle classe id={} ; "
                                + "crédit de {} non reporté pour l'élève id={} — à régulariser manuellement.",
                        event.newClassId(), credit, event.studentId());
                publishSurplus(oldInvoices.get(0).getTenantId(), event, credit);
            } else {
                log.info("Transfert de classe : aucun frais MENSUALITE configuré pour la nouvelle classe id={} ; "
                        + "rien à générer pour l'élève id={}.", event.newClassId(), event.studentId());
            }
            return;
        }
        SchoolFee newFee = newFees.get(0);

        List<Invoice> newInvoices;
        try {
            newInvoices = invoiceUseCase.generateMonthly(
                    new GenerateMonthlyCommand(newFee.getTenantId(), event.studentId(), newFee.getId(), event.academicYearId())).created();
        } catch (RuntimeException ex) {
            log.error("Transfert de classe : échec de génération des mensualités de la nouvelle classe id={} "
                    + "pour l'élève id={} : {}", event.newClassId(), event.studentId(), ex.getMessage(), ex);
            return;
        }

        // Retour comptable réel : un parent qui avait réglé toute l'année avec la remise "paiement
        // anticipé" doit en bénéficier aussi sur la nouvelle classe — sinon le crédit reporté (déjà
        // net de cette remise) se compare à un total de la nouvelle classe resté au plein tarif, ce
        // qui masque un vrai surplus à rembourser. Rejoué AVANT le report de crédit ci-dessous (tant
        // que les nouvelles factures sont encore impayées — condition exigée par
        // applyEarlyPaymentDiscount) pour que le crédit se compare ensuite au total déjà remisé.
        boolean hadEarlyPaymentDiscount = oldInvoices.stream().anyMatch(i ->
                i.getDiscountReason() != null && i.getDiscountReason().startsWith(EARLY_PAYMENT_DISCOUNT_REASON_PREFIX));
        if (hadEarlyPaymentDiscount) {
            newInvoices = invoiceUseCase.applyEarlyPaymentDiscount(event.studentId(), newFee.getId());
        }

        BigDecimal remaining = credit;
        List<Invoice> sortedNew = newInvoices.stream()
                .sorted(Comparator.comparing(Invoice::getInstallmentId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        for (Invoice inv : sortedNew) {
            if (remaining.signum() <= 0) break;
            // Le solde encore net de remise (jamais le total BRUT) — sans ça, une remise (ci-dessus
            // ou une exonération déjà appliquée à la génération) serait reportée en trop, rendant le
            // solde restant négatif au lieu de rester à 0.
            BigDecimal toApply = remaining.min(inv.getRemainingBalance());
            invoiceUseCase.applyCredit(inv.getId(), toApply, "Transfert de classe");
            remaining = remaining.subtract(toApply);
        }
        if (remaining.signum() > 0) {
            log.warn("Transfert de classe : reliquat de crédit {} non affecté (nouvelles mensualités insuffisantes) "
                    + "pour l'élève id={} — à régulariser manuellement.", remaining, event.studentId());
            publishSurplus(newFee.getTenantId(), event, remaining);
        }
    }

    /** Surplus jamais reporté sur aucune facture (le parent avait déjà réglé plus que ce que coûte la
     * nouvelle classe) — à rembourser, pas à laisser filer silencieusement dans les logs (§retour
     * comptable, cas réel signalé). Persisté (visible sur le prochain reçu de l'élève tant qu'il
     * n'est pas marqué remboursé) ET publié pour l'alerte SMS immédiate à l'école. */
    private void publishSurplus(Long tenantId, EnrollmentClassChangedEvent event, BigDecimal surplus) {
        classTransferRefundUseCase.record(tenantId, event.studentId(), event.oldClassId(), event.newClassId(),
                surplus, "Transfert de classe (nouvelle classe moins chère)");
        eventPublisher.publishEvent(new ClassTransferCreditSurplusEvent(
                tenantId, event.studentId(), event.oldClassId(), event.newClassId(), surplus));
    }
}
