package co.edu.univalle.fleetops.vehicles.application.result;

import java.util.List;
import java.util.UUID;

/**
 * Respuesta de GET /vehicles/{id}/history.
 *
 * @param vehicleId vehículo consultado
 * @param plate placa del vehículo
 * @param content cambios de la página, del más reciente al más antiguo
 * @param page número de página desde 0
 * @param size tamaño de página
 * @param total total de cambios del vehículo
 */
public record VehicleHistoryResult(UUID vehicleId, String plate, List<StatusHistoryItemResult> content, int page,
                                   int size, long total) {
}
