package co.edu.univalle.fleetops.vehicles.infrastructure.web.dto;

import co.edu.univalle.fleetops.vehicles.domain.model.StatusChangeCause;
import co.edu.univalle.fleetops.vehicles.domain.model.VehicleStatus;
import java.time.OffsetDateTime;

/**
 * Un cambio de estado en GET /vehicles/{id}/history, en snake_case.
 *
 * @param changedAt {@code changed_at}, en GMT-5
 * @param fromStatus {@code from_status}; nulo en el alta
 * @param toStatus {@code to_status}
 * @param cause causa del cambio
 * @param sourceId {@code source_id}: id de la ruta, incidente, mantenimiento o documento que lo originó
 */
public record StatusHistoryItemResponse(OffsetDateTime changedAt, VehicleStatus fromStatus, VehicleStatus toStatus,
                                        StatusChangeCause cause, String sourceId) {
}
