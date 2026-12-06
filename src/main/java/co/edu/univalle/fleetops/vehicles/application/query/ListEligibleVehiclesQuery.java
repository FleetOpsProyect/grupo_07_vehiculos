package co.edu.univalle.fleetops.vehicles.application.query;

import co.edu.univalle.fleetops.vehicles.domain.exception.FieldError;
import co.edu.univalle.fleetops.vehicles.domain.model.VehicleType;
import java.time.LocalDate;
import java.util.List;

/**
 * Filtros de GET /vehicles?valid_until=... (vehículos aptos para asignar).
 *
 * @param type filtro opcional por tipo
 * @param validUntil fecha hasta la que deben estar vigentes los documentos; nula si no tenía formato válido
 * @param preValidationErrors errores detectados en la capa de entrada (formato de fecha o de tipo)
 */
public record ListEligibleVehiclesQuery(VehicleType type, LocalDate validUntil, List<FieldError> preValidationErrors) {

    /**
     * Crea la consulta sin errores previos de validación.
     *
     * @param type filtro opcional por tipo
     * @param validUntil fecha hasta la que deben estar vigentes los documentos
     */
    public ListEligibleVehiclesQuery(VehicleType type, LocalDate validUntil) {
        this(type, validUntil, List.of());
    }
}
