package gn.lacaeducation.grading.application.port.out;

import java.util.List;

/** Fusionne plusieurs PDF déjà générés en un seul document (§retour utilisateur : "donner la
 * possibilité d'imprimer les bulletins mensuels... aussi en planche") — une "planche" de bulletins,
 * tous les élèves d'une classe à la suite dans un seul fichier, pour une seule impression groupée au
 * lieu d'un téléchargement par élève. Chaque document source garde toutes ses pages, dans l'ordre de
 * la liste fournie. */
public interface PdfMergerPort {
    byte[] merge(List<byte[]> pdfs);
}
