package co.edu.univalle.fleetops.vehicles.application.consumer;

import co.edu.univalle.fleetops.vehicles.application.event.EventData;
import co.edu.univalle.fleetops.vehicles.application.event.IncomingEvent;
import co.edu.univalle.fleetops.vehicles.application.event.VehicleEvents;
import co.edu.univalle.fleetops.vehicles.application.exception.InvalidEventDataException;
import co.edu.univalle.fleetops.vehicles.application.port.out.EventOutbox;
import co.edu.univalle.fleetops.vehicles.application.port.out.StatusHistoryRepository;
import co.edu.univalle.fleetops.vehicles.application.port.out.VehicleRepository;
import co.edu.univalle.fleetops.vehicles.domain.model.BlockType;
import co.edu.univalle.fleetops.vehicles.domain.model.StatusChangeCause;
import co.edu.univalle.fleetops.vehicles.domain.model.Vehicle;
import co.edu.univalle.fleetops.vehicles.domain.model.VehicleStatus;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@code maintenance_completed_event} (Mantenimiento, G3): quita {@code MAINTENANCE:<maintenance_id>} y, si trae
 * {@code incident_id}, también {@code INCIDENT:<incident_id>}. Un mantenimiento correctivo puede no tener bloqueo
 * de mantenimiento (el PUT solo se acepta desde ACTIVE), así que cada bloqueo se quita si existe. El historial y
 * {@code vehicle_status_changed_event} se registran solo si cambia el estado.
 */
public class MaintenanceCompletedHandler extends VehicleEventHandler {

    /** Tipo de evento que atiende. */
    public static final String EVENT_TYPE = "maintenance_completed_event";

    private static final Logger LOG = LoggerFactory.getLogger(MaintenanceCompletedHandler.class);
    private static final String MAINTENANCE_ID = "maintenance_id";
    /** Nombre que usa el catálogo de G3; se acepta mientras se confirma el definitivo. */
    private static final String MAINTENANCE_ORDER_ID = "maintenance_order_id";

    /**
     * Crea el consumidor.
     *
     * @param vehicles persistencia de vehículos
     * @param history persistencia del historial de estados
     * @param outbox registro de eventos en la misma transacción
     * @param clock reloj en GMT-5
     */
    public MaintenanceCompletedHandler(VehicleRepository vehicles, StatusHistoryRepository history,
                                       EventOutbox outbox, Clock clock) {
        super(vehicles, history, outbox, clock);
    }

    @Override
    public String eventType() {
        return EVENT_TYPE;
    }

    @Override
    public boolean handle(IncomingEvent event) {
        Payload payload = read(event);
        Optional<Vehicle> found = activeVehicle(payload.vehicleId());
        if (found.isEmpty()) {
            LOG.warn("Maintenance {} completed for unknown or deleted vehicle {}", payload.maintenanceId(),
                    payload.vehicleId());
            return false;
        }
        List<String> keys = new ArrayList<>();
        keys.add(BlockType.MAINTENANCE + ":" + payload.maintenanceId());
        if (payload.incidentId() != null) {
            keys.add(BlockType.INCIDENT + ":" + payload.incidentId());
        }
        Vehicle vehicle = found.get();
        VehicleStatus previous = vehicle.status();
        OffsetDateTime now = now();
        if (!vehicle.removeBlocks(keys, now)) {
            LOG.info("Vehicle {} has no block for maintenance {}: nothing to change", payload.vehicleId(),
                    payload.maintenanceId());
            return false;
        }
        Vehicle saved = save(vehicle);
        if (saved.status() != previous) {
            recordStatusChange(saved, previous, StatusChangeCause.MAINTENANCE_COMPLETED, BlockType.MAINTENANCE.name(),
                    VehicleEvents.BLOCK_REMOVED, payload.maintenanceId().toString(), payload.incidentId(), now);
        }
        return true;
    }

    private static Payload read(IncomingEvent event) {
        Map<String, Object> data = event.data();
        String idField = !data.containsKey(MAINTENANCE_ID) && data.containsKey(MAINTENANCE_ORDER_ID)
                ? MAINTENANCE_ORDER_ID : MAINTENANCE_ID;
        try {
            return new Payload(EventData.uuid(data, "vehicle_id"), EventData.uuid(data, idField),
                    EventData.optionalText(data, "incident_id"));
        } catch (InvalidEventDataException invalid) {
            // El mensaje no se borra: tras 3 intentos SQS lo pasa a la DLQ
            LOG.error("Invalid {}: {}", EVENT_TYPE, invalid.getMessage());
            throw invalid;
        }
    }

    private record Payload(UUID vehicleId, UUID maintenanceId, String incidentId) {
    }
}
