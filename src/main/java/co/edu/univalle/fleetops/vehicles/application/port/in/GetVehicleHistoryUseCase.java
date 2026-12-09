package co.edu.univalle.fleetops.vehicles.application.port.in;

import co.edu.univalle.fleetops.vehicles.application.query.VehicleHistoryQuery;
import co.edu.univalle.fleetops.vehicles.application.result.VehicleHistoryResult;

/** Historial de estados de un vehículo (GET /vehicles/{id}/history). */
public interface GetVehicleHistoryUseCase {

    /**
     * Ejecuta el caso de uso.
     *
     * @param query vehículo y paginación
     * @return la página del historial
     */
    VehicleHistoryResult execute(VehicleHistoryQuery query);
}
