package co.edu.univalle.fleetops.vehicles.infrastructure.web.dto;

import java.util.List;
import java.util.UUID;

/**
 * Respuesta de GET /vehicles/{id}/history con el formato de paginación de las convenciones del curso.
 *
 * @param vehicleId {@code vehicle_id}
 * @param plate placa del vehículo
 * @param content cambios de la página, del más reciente al más antiguo
 * @param page número de página desde 0
 * @param size tamaño de página
 * @param total total de cambios del vehículo
 */
public record VehicleHistoryResponse(UUID vehicleId, String plate, List<StatusHistoryItemResponse> content,
                                     int page, int size, long total) {
}
