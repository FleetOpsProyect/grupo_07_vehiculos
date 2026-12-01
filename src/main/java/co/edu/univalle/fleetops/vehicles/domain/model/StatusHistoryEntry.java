package co.edu.univalle.fleetops.vehicles.domain.model;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Registro de trazabilidad de un cambio de estado.
 *
 * @param id identificador del registro
 * @param vehicleId vehículo afectado
 * @param fromStatus estado anterior; nulo en el alta
 * @param toStatus estado nuevo
 * @param cause causa del cambio
 * @param sourceId id del origen del cambio (por ejemplo el mantenimiento), si lo hay
 * @param changedAt momento del cambio
 * @param incidentId incidente relacionado con el cambio, si lo hay
 */
public record StatusHistoryEntry(UUID id, UUID vehicleId, VehicleStatus fromStatus, VehicleStatus toStatus,
                                 StatusChangeCause cause, String sourceId, OffsetDateTime changedAt,
                                 String incidentId) {

    /**
     * Crea un registro nuevo con id generado.
     *
     * @param vehicleId vehículo afectado
     * @param fromStatus estado anterior; nulo en el alta
     * @param toStatus estado nuevo
     * @param cause causa del cambio
     * @param sourceId id del origen del cambio, si lo hay
     * @param changedAt momento del cambio
     * @return el registro listo para guardar
     */
    public static StatusHistoryEntry of(UUID vehicleId, VehicleStatus fromStatus, VehicleStatus toStatus,
                                        StatusChangeCause cause, String sourceId, OffsetDateTime changedAt) {
        return of(vehicleId, fromStatus, toStatus, cause, sourceId, null, changedAt);
    }

    /**
     * Crea un registro nuevo que además referencia un incidente.
     *
     * @param vehicleId vehículo afectado
     * @param fromStatus estado anterior
     * @param toStatus estado nuevo
     * @param cause causa del cambio
     * @param sourceId id del origen del cambio
     * @param incidentId incidente relacionado, o nulo
     * @param changedAt momento del cambio
     * @return el registro listo para guardar
     */
    public static StatusHistoryEntry of(UUID vehicleId, VehicleStatus fromStatus, VehicleStatus toStatus,
                                        StatusChangeCause cause, String sourceId, String incidentId,
                                        OffsetDateTime changedAt) {
        return new StatusHistoryEntry(UUID.randomUUID(), vehicleId, fromStatus, toStatus, cause, sourceId,
                changedAt, incidentId);
    }
}
