package co.edu.univalle.fleetops.vehicles.application.consumer;

import static co.edu.univalle.fleetops.vehicles.application.support.VehicleFixtures.NOW;
import static co.edu.univalle.fleetops.vehicles.application.support.VehicleFixtures.activeVehicle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.edu.univalle.fleetops.vehicles.application.event.IncomingEvent;
import co.edu.univalle.fleetops.vehicles.application.event.VehicleEvents;
import co.edu.univalle.fleetops.vehicles.application.exception.ConcurrentVehicleUpdateException;
import co.edu.univalle.fleetops.vehicles.application.exception.InvalidEventDataException;
import co.edu.univalle.fleetops.vehicles.domain.model.BlockType;
import co.edu.univalle.fleetops.vehicles.domain.model.StatusChangeCause;
import co.edu.univalle.fleetops.vehicles.domain.model.StatusHistoryEntry;
import co.edu.univalle.fleetops.vehicles.domain.model.Vehicle;
import co.edu.univalle.fleetops.vehicles.domain.model.VehicleStatus;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MaintenanceCompletedHandlerTest extends ConsumerTestSupport {

    private static final UUID ORDER = UUID.randomUUID();

    private MaintenanceCompletedHandler handler;

    @BeforeEach
    void setUp() {
        handler = new MaintenanceCompletedHandler(vehicles, history, outbox, clock);
    }

    @Test
    void eventType_isMaintenanceCompleted() {
        assertThat(handler.eventType()).isEqualTo("maintenance_completed_event");
    }

    @Test
    void handle_preventive_removesTheMaintenanceBlockAndReturnsToActive() {
        Vehicle vehicle = activeVehicle();
        UUID orderId = UUID.randomUUID();
        vehicle.startMaintenance(orderId, NOW);
        stored(vehicle);

        boolean changed = handler.handle(event(handler.eventType(), "vehicle_id", vehicle.id().toString(),
                "maintenance_order_id", orderId.toString(), "incident_id", null, "maintenance_type", "PREVENTIVE"));

        assertThat(changed).isTrue();
        assertThat(vehicle.status()).isEqualTo(VehicleStatus.ACTIVE);
        assertThat(historyEntry().cause()).isEqualTo(StatusChangeCause.MAINTENANCE_COMPLETED);
        assertThat(recordedData(VehicleEvents.STATUS_CHANGED, vehicle))
                .containsEntry("previous_status", "IN_MAINTENANCE")
                .containsEntry("status", "ACTIVE")
                .containsEntry("cause", Map.of("type", "MAINTENANCE", "action", "BLOCK_REMOVED",
                        "source_id", orderId.toString()))
                .containsEntry("active_blocks", List.of())
                .containsEntry("is_assignable", true);
    }

    @Test
    void handle_corrective_alsoRemovesTheIncidentBlock() {
        Vehicle vehicle = activeVehicle();
        vehicle.addBlock(BlockType.INCIDENT, "inc-1", null, NOW);
        vehicle.addBlock(BlockType.MAINTENANCE, ORDER.toString(), "CORRECTIVE", NOW);
        stored(vehicle);

        handler.handle(event(handler.eventType(), "vehicle_id", vehicle.id().toString(),
                "maintenance_id", ORDER.toString(), "incident_id", "inc-1"));

        assertThat(vehicle.blocks()).isEmpty();
        assertThat(vehicle.status()).isEqualTo(VehicleStatus.ACTIVE);
    }

    @Test
    void handle_maintenanceAlreadyRemoved_changesNothing() {
        Vehicle vehicle = activeVehicle();
        stored(vehicle);

        boolean changed = handler.handle(event(handler.eventType(), "vehicle_id", vehicle.id().toString(),
                "maintenance_id", ORDER.toString()));

        assertThat(changed).isFalse();
        nothingChanged();
    }

    @Test
    void handle_unknownVehicle_isIgnored() {
        UUID id = UUID.randomUUID();
        unknown(id);

        assertThat(handler.handle(event(handler.eventType(), "vehicle_id", id.toString(),
                "maintenance_id", ORDER.toString()))).isFalse();
        nothingChanged();
    }

    @Test
    void handle_withoutMaintenanceId_isInvalid() {
        var invalid = event(handler.eventType(), "vehicle_id", UUID.randomUUID().toString());

        assertThatThrownBy(() -> handler.handle(invalid)).isInstanceOf(InvalidEventDataException.class);
    }

    private IncomingEvent completed(Vehicle vehicle, String incidentId) {
        return event(handler.eventType(), "vehicle_id", vehicle.id().toString(),
                "maintenance_id", ORDER.toString(), "incident_id", incidentId);
    }

    @Test
    void handle_withIncident_recordsBothIdsInTheHistory() {
        Vehicle vehicle = activeVehicle();
        vehicle.startMaintenance(ORDER, NOW);
        vehicle.addBlock(BlockType.INCIDENT, "inc-1", null, NOW);
        stored(vehicle);

        handler.handle(completed(vehicle, "inc-1"));

        assertThat(vehicle.status()).isEqualTo(VehicleStatus.ACTIVE);
        StatusHistoryEntry recorded = historyEntry();
        assertThat(recorded.sourceId()).isEqualTo(ORDER.toString());
        assertThat(recorded.incidentId()).isEqualTo("inc-1");
    }

    @Test
    void handle_otherIncidentOpen_savesButDoesNotRecordOrPublish() {
        Vehicle vehicle = activeVehicle();
        vehicle.startMaintenance(ORDER, NOW);
        vehicle.addBlock(BlockType.INCIDENT, "inc-2", null, NOW);
        stored(vehicle);

        assertThat(handler.handle(completed(vehicle, null))).isTrue();

        assertThat(vehicle.status()).isEqualTo(VehicleStatus.BLOCKED);
        assertThat(vehicle.blocks()).singleElement()
                .satisfies(block -> assertThat(block.blockKey()).isEqualTo("INCIDENT:inc-2"));
        verify(vehicles).save(vehicle);
        verifyNoInteractions(history, outbox);
    }

    @Test
    void handle_otherMaintenanceOpen_staysInMaintenance() {
        Vehicle vehicle = activeVehicle();
        vehicle.startMaintenance(ORDER, NOW);
        vehicle.addBlock(BlockType.MAINTENANCE, "other-order", null, NOW);
        stored(vehicle);

        handler.handle(completed(vehicle, null));

        assertThat(vehicle.status()).isEqualTo(VehicleStatus.IN_MAINTENANCE);
        verifyNoInteractions(history, outbox);
    }

    @Test
    void handle_documentBlockLeft_becomesInactiveByDocuments() {
        Vehicle vehicle = activeVehicle();
        vehicle.startMaintenance(ORDER, NOW);
        vehicle.addBlock(BlockType.DOCUMENT, "doc-1", "SOAT", NOW);
        stored(vehicle);

        handler.handle(completed(vehicle, null));

        assertThat(vehicle.status()).isEqualTo(VehicleStatus.INACTIVE_EXPIRED_DOCUMENTS);
        assertThat(historyEntry().toStatus()).isEqualTo(VehicleStatus.INACTIVE_EXPIRED_DOCUMENTS);
    }

    @Test
    void handle_deletedVehicle_isIgnored() {
        Vehicle vehicle = activeVehicle();
        vehicle.markDeleted(NOW);
        stored(vehicle);

        assertThat(handler.handle(completed(vehicle, null))).isFalse();
        nothingChanged();
    }

    @Test
    void handle_catalogFieldName_isAlsoAccepted() {
        Vehicle vehicle = activeVehicle();
        vehicle.startMaintenance(ORDER, NOW);
        stored(vehicle);

        handler.handle(event(handler.eventType(), "vehicle_id", vehicle.id().toString(),
                "maintenance_order_id", ORDER.toString()));

        assertThat(vehicle.status()).isEqualTo(VehicleStatus.ACTIVE);
    }

    @Test
    void handle_maintenanceIdNotUuid_isInvalid() {
        var invalid = event(handler.eventType(), "vehicle_id", UUID.randomUUID().toString(),
                "maintenance_id", "manto-123");

        assertThatThrownBy(() -> handler.handle(invalid)).isInstanceOf(InvalidEventDataException.class);
        nothingChanged();
    }

    @Test
    void handle_withoutVehicleId_isInvalid() {
        var invalid = event(handler.eventType(), "maintenance_id", ORDER.toString());

        assertThatThrownBy(() -> handler.handle(invalid)).isInstanceOf(InvalidEventDataException.class);
        nothingChanged();
    }

    @Test
    void handle_versionConflictOnSave_propagatesSoTheMessageIsRetried() {
        Vehicle vehicle = activeVehicle();
        vehicle.startMaintenance(ORDER, NOW);
        stored(vehicle);
        when(vehicles.save(vehicle)).thenThrow(new ConcurrentVehicleUpdateException(new RuntimeException()));
        IncomingEvent completed = completed(vehicle, null);

        assertThatThrownBy(() -> handler.handle(completed)).isInstanceOf(ConcurrentVehicleUpdateException.class);
        verifyNoInteractions(history, outbox);
    }
}
