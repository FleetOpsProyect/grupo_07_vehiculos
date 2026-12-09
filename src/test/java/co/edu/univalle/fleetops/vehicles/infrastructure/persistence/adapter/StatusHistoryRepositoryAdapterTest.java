package co.edu.univalle.fleetops.vehicles.infrastructure.persistence.adapter;

import static co.edu.univalle.fleetops.vehicles.application.support.VehicleFixtures.NOW;
import static co.edu.univalle.fleetops.vehicles.application.support.VehicleFixtures.activeVehicle;
import static co.edu.univalle.fleetops.vehicles.application.support.VehicleFixtures.details;
import static org.assertj.core.api.Assertions.assertThat;

import co.edu.univalle.fleetops.vehicles.infrastructure.support.PostgresIntegrationTest;
import co.edu.univalle.fleetops.vehicles.application.port.out.StatusHistoryRepository;
import co.edu.univalle.fleetops.vehicles.application.port.out.VehicleRepository;
import co.edu.univalle.fleetops.vehicles.application.result.PageResult;
import co.edu.univalle.fleetops.vehicles.domain.model.StatusChangeCause;
import co.edu.univalle.fleetops.vehicles.domain.model.StatusHistoryEntry;
import co.edu.univalle.fleetops.vehicles.domain.model.Vehicle;
import co.edu.univalle.fleetops.vehicles.domain.model.VehicleStatus;
import co.edu.univalle.fleetops.vehicles.domain.model.VehicleType;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class StatusHistoryRepositoryAdapterTest extends PostgresIntegrationTest {

    @Autowired
    private StatusHistoryRepository history;
    @Autowired
    private VehicleRepository vehicles;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void save_storesEntryWithAllColumns() {
        Vehicle vehicle = vehicles.save(activeVehicle());

        history.save(StatusHistoryEntry.of(vehicle.id(), null, VehicleStatus.ACTIVE,
                StatusChangeCause.VEHICLE_CREATED, "src-1", NOW));

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM status_history");
        assertThat(row.get("vehicle_id")).isEqualTo(vehicle.id());
        assertThat(row.get("from_status")).isNull();
        assertThat(row.get("to_status")).isEqualTo("ACTIVE");
        assertThat(row.get("cause")).isEqualTo("VEHICLE_CREATED");
        assertThat(row.get("source_id")).isEqualTo("src-1");
    }

    @Test
    void findByVehicle_returnsOnlyThatVehicleNewestFirstAndPaged() {
        Vehicle vehicle = vehicles.save(activeVehicle());
        Vehicle other = vehicles.save(Vehicle.register("XYZ789", VehicleType.CAR, details(), BigDecimal.TEN,
                NOW.minusDays(1)));
        history.save(StatusHistoryEntry.of(vehicle.id(), null, VehicleStatus.ACTIVE,
                StatusChangeCause.VEHICLE_CREATED, null, NOW.minusDays(30)));
        history.save(StatusHistoryEntry.of(vehicle.id(), VehicleStatus.IN_MAINTENANCE, VehicleStatus.ACTIVE,
                StatusChangeCause.MAINTENANCE_COMPLETED, "mnt-1", NOW));
        history.save(StatusHistoryEntry.of(vehicle.id(), VehicleStatus.ACTIVE, VehicleStatus.IN_MAINTENANCE,
                StatusChangeCause.MAINTENANCE_STARTED, "mnt-1", NOW.minusDays(2)));
        history.save(StatusHistoryEntry.of(other.id(), null, VehicleStatus.ACTIVE,
                StatusChangeCause.VEHICLE_CREATED, null, NOW));

        PageResult<StatusHistoryEntry> first = history.findByVehicle(vehicle.id(), 0, 2);
        PageResult<StatusHistoryEntry> second = history.findByVehicle(vehicle.id(), 1, 2);

        assertThat(first.total()).isEqualTo(3);
        assertThat(first.content()).extracting(StatusHistoryEntry::cause).containsExactly(
                StatusChangeCause.MAINTENANCE_COMPLETED, StatusChangeCause.MAINTENANCE_STARTED);
        assertThat(first.content().get(0).sourceId()).isEqualTo("mnt-1");
        assertThat(first.content().get(0).fromStatus()).isEqualTo(VehicleStatus.IN_MAINTENANCE);
        assertThat(second.content()).extracting(StatusHistoryEntry::cause)
                .containsExactly(StatusChangeCause.VEHICLE_CREATED);
        assertThat(second.content().get(0).fromStatus()).isNull();
    }

    @Test
    void findByVehicle_vehicleWithoutHistory_returnsEmptyPage() {
        Vehicle vehicle = vehicles.save(activeVehicle());

        PageResult<StatusHistoryEntry> page = history.findByVehicle(vehicle.id(), 0, 20);

        assertThat(page.content()).isEmpty();
        assertThat(page.total()).isZero();
    }
}
