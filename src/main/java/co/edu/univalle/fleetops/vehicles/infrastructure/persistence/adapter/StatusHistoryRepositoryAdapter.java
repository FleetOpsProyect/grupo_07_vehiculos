package co.edu.univalle.fleetops.vehicles.infrastructure.persistence.adapter;

import co.edu.univalle.fleetops.vehicles.infrastructure.persistence.entity.StatusHistoryEntity;
import co.edu.univalle.fleetops.vehicles.infrastructure.persistence.mapper.StatusHistoryMapper;
import co.edu.univalle.fleetops.vehicles.infrastructure.persistence.repository.StatusHistoryJpaRepository;
import co.edu.univalle.fleetops.vehicles.application.port.out.StatusHistoryRepository;
import co.edu.univalle.fleetops.vehicles.application.result.PageResult;
import co.edu.univalle.fleetops.vehicles.domain.model.StatusHistoryEntry;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Adaptador JPA del puerto {@link StatusHistoryRepository}. */
@Repository
public class StatusHistoryRepositoryAdapter implements StatusHistoryRepository {

    /** Más reciente primero; el id desempata dos cambios con la misma marca de tiempo. */
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("changedAt"), Sort.Order.desc("id"));

    private final StatusHistoryJpaRepository jpa;
    private final StatusHistoryMapper mapper;

    /**
     * Crea el adaptador.
     *
     * @param jpa repositorio Spring Data
     * @param mapper conversión dominio-JPA
     */
    public StatusHistoryRepositoryAdapter(StatusHistoryJpaRepository jpa, StatusHistoryMapper mapper) {
        this.jpa = jpa;
        this.mapper = mapper;
    }

    @Override
    @Transactional
    public void save(StatusHistoryEntry entry) {
        jpa.save(mapper.toEntity(entry));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResult<StatusHistoryEntry> findByVehicle(UUID vehicleId, int page, int size) {
        Page<StatusHistoryEntity> found = jpa.findByVehicleId(vehicleId, PageRequest.of(page, size, NEWEST_FIRST));
        return new PageResult<>(found.getContent().stream().map(mapper::toDomain).toList(), page, size,
                found.getTotalElements());
    }
}
