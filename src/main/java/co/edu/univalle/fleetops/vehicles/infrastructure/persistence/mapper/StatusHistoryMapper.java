package co.edu.univalle.fleetops.vehicles.infrastructure.persistence.mapper;

import co.edu.univalle.fleetops.vehicles.infrastructure.persistence.entity.StatusHistoryEntity;
import co.edu.univalle.fleetops.vehicles.domain.model.StatusHistoryEntry;
import org.springframework.stereotype.Component;

/** Convierte un registro del historial entre el dominio y su fila JPA. */
@Component
public class StatusHistoryMapper {

    /**
     * Crea la fila a partir del registro del dominio.
     *
     * @param entry registro del dominio
     * @return la fila lista para guardar
     */
    public StatusHistoryEntity toEntity(StatusHistoryEntry entry) {
        StatusHistoryEntity entity = new StatusHistoryEntity();
        entity.setId(entry.id());
        entity.setVehicleId(entry.vehicleId());
        entity.setFromStatus(entry.fromStatus());
        entity.setToStatus(entry.toStatus());
        entity.setCause(entry.cause());
        entity.setSourceId(entry.sourceId());
        entity.setIncidentId(entry.incidentId());
        entity.setChangedAt(entry.changedAt());
        return entity;
    }

    /**
     * Crea el registro del dominio a partir de la fila.
     *
     * @param entity fila leída
     * @return el registro del dominio
     */
    public StatusHistoryEntry toDomain(StatusHistoryEntity entity) {
        return new StatusHistoryEntry(entity.getId(), entity.getVehicleId(), entity.getFromStatus(),
                entity.getToStatus(), entity.getCause(), entity.getSourceId(), entity.getChangedAt(),
                entity.getIncidentId());
    }
}
