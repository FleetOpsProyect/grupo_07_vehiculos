package co.edu.univalle.fleetops.vehicles.application.usecase;

import static co.edu.univalle.fleetops.vehicles.application.support.VehicleFixtures.NOW;
import static co.edu.univalle.fleetops.vehicles.application.support.VehicleFixtures.activeVehicle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.edu.univalle.fleetops.vehicles.application.port.out.StatusHistoryRepository;
import co.edu.univalle.fleetops.vehicles.application.port.out.VehicleRepository;
import co.edu.univalle.fleetops.vehicles.application.query.VehicleHistoryQuery;
import co.edu.univalle.fleetops.vehicles.application.result.PageResult;
import co.edu.univalle.fleetops.vehicles.application.result.StatusHistoryItemResult;
import co.edu.univalle.fleetops.vehicles.application.result.VehicleHistoryResult;
import co.edu.univalle.fleetops.vehicles.domain.exception.FieldError;
import co.edu.univalle.fleetops.vehicles.domain.exception.ValidationException;
import co.edu.univalle.fleetops.vehicles.domain.exception.VehicleNotFoundException;
import co.edu.univalle.fleetops.vehicles.domain.model.StatusChangeCause;
import co.edu.univalle.fleetops.vehicles.domain.model.StatusHistoryEntry;
import co.edu.univalle.fleetops.vehicles.domain.model.Vehicle;
import co.edu.univalle.fleetops.vehicles.domain.model.VehicleStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class GetVehicleHistoryServiceTest {

    @Mock
    private VehicleRepository vehicles;
    @Mock
    private StatusHistoryRepository history;
    @InjectMocks
    private GetVehicleHistoryService service;

    @Test
    void execute_existingVehicle_returnsPageWithPlateAndMappedEntries() {
        Vehicle vehicle = activeVehicle();
        StatusHistoryEntry maintenance = StatusHistoryEntry.of(vehicle.id(), VehicleStatus.ACTIVE,
                VehicleStatus.IN_MAINTENANCE, StatusChangeCause.MAINTENANCE_STARTED, "mnt-1", NOW);
        StatusHistoryEntry created = StatusHistoryEntry.of(vehicle.id(), null, VehicleStatus.ACTIVE,
                StatusChangeCause.VEHICLE_CREATED, null, NOW.minusDays(30));
        when(vehicles.findById(vehicle.id())).thenReturn(Optional.of(vehicle));
        when(history.findByVehicle(vehicle.id(), 0, 20))
                .thenReturn(new PageResult<>(List.of(maintenance, created), 0, 20, 2));

        VehicleHistoryResult result = service.execute(new VehicleHistoryQuery(vehicle.id(), 0, 20));

        assertThat(result.vehicleId()).isEqualTo(vehicle.id());
        assertThat(result.plate()).isEqualTo("ABC123");
        assertThat(result.page()).isZero();
        assertThat(result.size()).isEqualTo(20);
        assertThat(result.total()).isEqualTo(2);
        assertThat(result.content()).containsExactly(
                new StatusHistoryItemResult(NOW, VehicleStatus.ACTIVE, VehicleStatus.IN_MAINTENANCE,
                        StatusChangeCause.MAINTENANCE_STARTED, "mnt-1"),
                new StatusHistoryItemResult(NOW.minusDays(30), null, VehicleStatus.ACTIVE,
                        StatusChangeCause.VEHICLE_CREATED, null));
    }

    @Test
    void execute_deletedVehicle_stillReturnsItsHistory() {
        Vehicle vehicle = activeVehicle();
        vehicle.markDeleted(NOW);
        when(vehicles.findById(vehicle.id())).thenReturn(Optional.of(vehicle));
        when(history.findByVehicle(vehicle.id(), 1, 5)).thenReturn(new PageResult<>(List.of(), 1, 5, 3));

        VehicleHistoryResult result = service.execute(new VehicleHistoryQuery(vehicle.id(), 1, 5));

        assertThat(result.content()).isEmpty();
        assertThat(result.total()).isEqualTo(3);
    }

    @Test
    void execute_unknownVehicle_throwsNotFoundWithoutReadingHistory() {
        UUID id = UUID.randomUUID();
        when(vehicles.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.execute(new VehicleHistoryQuery(id, 0, 20)))
                .isInstanceOf(VehicleNotFoundException.class);
        verifyNoInteractions(history);
    }

    @Test
    void execute_negativePageAndZeroSize_reportsBothWithoutTouchingPorts() {
        assertThatThrownBy(() -> service.execute(new VehicleHistoryQuery(UUID.randomUUID(), -1, 0)))
                .isInstanceOfSatisfying(ValidationException.class, ex -> assertThat(ex.errors())
                        .containsExactly(new FieldError("page", "OUT_OF_RANGE"),
                                new FieldError("size", "OUT_OF_RANGE")));
        verifyNoInteractions(vehicles, history);
    }

    @Test
    void execute_sizeAboveMaximum_isOutOfRange() {
        assertThatThrownBy(() -> service.execute(new VehicleHistoryQuery(UUID.randomUUID(), 0, 101)))
                .isInstanceOfSatisfying(ValidationException.class, ex -> assertThat(ex.errors())
                        .containsExactly(new FieldError("size", "OUT_OF_RANGE")));
    }

    @Test
    void execute_formatErrorsFromInput_areReportedTogetherWithRangeErrors() {
        VehicleHistoryQuery query = new VehicleHistoryQuery(UUID.randomUUID(), 0, 0,
                List.of(new FieldError("page", "INVALID_FORMAT")));

        assertThatThrownBy(() -> service.execute(query))
                .isInstanceOfSatisfying(ValidationException.class, ex -> assertThat(ex.errors())
                        .containsExactly(new FieldError("page", "INVALID_FORMAT"),
                                new FieldError("size", "OUT_OF_RANGE")));
    }
}
