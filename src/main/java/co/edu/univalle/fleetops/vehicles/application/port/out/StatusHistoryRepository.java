package co.edu.univalle.fleetops.vehicles.application.port.out;

import co.edu.univalle.fleetops.vehicles.application.result.PageResult;
import co.edu.univalle.fleetops.vehicles.domain.model.StatusHistoryEntry;
import java.util.UUID;

/** Persistencia del historial de cambios de estado. */
public interface StatusHistoryRepository {

    /**
     * Guarda un registro del historial.
     *
     * @param entry registro a guardar
     */
    void save(StatusHistoryEntry entry);

    /**
     * Página del historial de un vehículo, del cambio más reciente al más antiguo.
     *
     * @param vehicleId vehículo consultado
     * @param page página desde 0
     * @param size tamaño de página
     * @return los registros de la página y el total del vehículo
     */
    PageResult<StatusHistoryEntry> findByVehicle(UUID vehicleId, int page, int size);
}
