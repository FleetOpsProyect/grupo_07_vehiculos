package co.edu.univalle.fleetops.vehicles.infrastructure.persistence.repository;

import co.edu.univalle.fleetops.vehicles.infrastructure.persistence.entity.StatusHistoryEntity;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/** Acceso Spring Data a la tabla {@code status_history}. */
public interface StatusHistoryJpaRepository extends JpaRepository<StatusHistoryEntity, UUID> {

    /**
     * Página del historial de un vehículo; usa el índice {@code (vehicle_id, changed_at)}.
     *
     * @param vehicleId vehículo consultado
     * @param pageable página y orden
     * @return la página de filas
     */
    Page<StatusHistoryEntity> findByVehicleId(UUID vehicleId, Pageable pageable);
}
