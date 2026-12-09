package co.edu.univalle.fleetops.vehicles.application.result;

import co.edu.univalle.fleetops.vehicles.domain.model.StatusChangeCause;
import co.edu.univalle.fleetops.vehicles.domain.model.StatusHistoryEntry;
import co.edu.univalle.fleetops.vehicles.domain.model.VehicleStatus;
import java.time.OffsetDateTime;

/**
 * Un cambio de estado del historial de un vehículo.
 *
 * @param changedAt momento del cambio
 * @param fromStatus estado anterior; nulo en el alta
 * @param toStatus estado nuevo
 * @param cause causa del cambio
 * @param sourceId id de lo que originó el cambio (ruta, incidente, mantenimiento o documento), si lo hay
 */
public record StatusHistoryItemResult(OffsetDateTime changedAt, VehicleStatus fromStatus, VehicleStatus toStatus,
                                      StatusChangeCause cause, String sourceId) {

    /**
     * Crea el resultado a partir del registro del dominio.
     *
     * @param entry registro del historial
     * @return el resultado para la capa de entrada
     */
    public static StatusHistoryItemResult from(StatusHistoryEntry entry) {
        return new StatusHistoryItemResult(entry.changedAt(), entry.fromStatus(), entry.toStatus(), entry.cause(),
                entry.sourceId());
    }
}
