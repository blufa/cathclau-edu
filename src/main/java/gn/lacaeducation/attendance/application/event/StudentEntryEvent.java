package gn.lacaeducation.attendance.application.event;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Publié au scan d'entrée (§retour fondateurs : retour à un SMS par scan, entrée ET sortie, plutôt
 * qu'un seul SMS combiné à la sortie) — {@code checkInTime} est celle de CE scan précis, pas
 * forcément le premier de la journée (un élève peut pointer plusieurs cycles entrée/sortie par jour,
 * ex. sortie/retour de pause, voir {@code StudentAttendanceService#recordEntry}).
 */
public record StudentEntryEvent(Long tenantId, Long studentId, Long classId, LocalDate date,
                                 LocalTime checkInTime, int lateMinutes) {
}
