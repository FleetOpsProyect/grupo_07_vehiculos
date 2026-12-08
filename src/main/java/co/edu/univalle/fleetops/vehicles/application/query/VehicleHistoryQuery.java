package co.edu.univalle.fleetops.vehicles.application.query;

import co.edu.univalle.fleetops.vehicles.domain.exception.FieldError;
import java.util.List;
import java.util.UUID;

/**
 * Parámetros de GET /vehicles/{id}/history.
 *
 * @param vehicleId vehículo consultado
 * @param page página desde 0
 * @param size tamaño de página, de 1 a 100
 * @param preValidationErrors errores de formato detectados en la capa de entrada
 */
public record VehicleHistoryQuery(UUID vehicleId, int page, int size, List<FieldError> preValidationErrors) {

    /**
     * Crea la consulta sin errores previos de validación.
     *
     * @param vehicleId vehículo consultado
     * @param page página desde 0
     * @param size tamaño de página, de 1 a 100
     */
    public VehicleHistoryQuery(UUID vehicleId, int page, int size) {
        this(vehicleId, page, size, List.of());
    }
}
