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
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@code document_expired_event} (Documentación, G1): si el dueño es un vehículo, agrega
 * {@code DOCUMENT:<document_id>} y el vehículo pasa a INACTIVE_EXPIRED_DOCUMENTS (si no tiene un bloqueo de
 * mayor prioridad). Los documentos de conductores se ignoran.
 */
public class DocumentExpiredHandler extends VehicleEventHandler {

    /** Tipo de evento que atiende. */
    public static final String EVENT_TYPE = "document_expired_event";
    /** Valor de {@code owner_type} de los documentos de vehículos. */
    public static final String VEHICLE_OWNER = "VEHICLE";

    private static final Logger LOG = LoggerFactory.getLogger(DocumentExpiredHandler.class);

    /**
     * Crea el consumidor.
     *
     * @param vehicles persistencia de vehículos
     * @param history persistencia del historial de estados
     * @param outbox registro de eventos en la misma transacción
     * @param clock reloj en GMT-5
     */
    public DocumentExpiredHandler(VehicleRepository vehicles, StatusHistoryRepository history, EventOutbox outbox,
                                  Clock clock) {
        super(vehicles, history, outbox, clock);
    }

    @Override
    public String eventType() {
        return EVENT_TYPE;
    }

    @Override
    public boolean handle(IncomingEvent event) {
        UUID vehicleId;
        String documentId;
        String documentType;
        try {
            if (!VEHICLE_OWNER.equals(EventData.text(event.data(), "owner_type"))) {
                return false;
            }
            vehicleId = EventData.uuid(event.data(), "owner_id");
            documentId = EventData.text(event.data(), "document_id");
            documentType = EventData.optionalText(event.data(), "document_type");
        } catch (InvalidEventDataException invalid) {
            LOG.error("Invalid payload in {} (event_id {}): {}", EVENT_TYPE, event.eventId(), invalid.getMessage());
            throw invalid;
        }
        Optional<Vehicle> found = activeVehicle(vehicleId);
        if (found.isEmpty()) {
            LOG.warn("Vehicle {} not found or deleted when processing {} (event_id {})",
                    vehicleId, EVENT_TYPE, event.eventId());
            return false;
        }
        Vehicle vehicle = found.get();
        VehicleStatus previous = vehicle.status();
        OffsetDateTime now = now();
        if (!vehicle.addBlock(BlockType.DOCUMENT, documentId, documentType, now)) {
            return false;
        }
        if (vehicle.status() != previous) {
            saveStatusChange(vehicle, previous, StatusChangeCause.DOCUMENT_EXPIRED, BlockType.DOCUMENT.name(),
                    VehicleEvents.BLOCK_ADDED, documentId, now);
        } else {
            save(vehicle);
        }
        return true;
    }
}