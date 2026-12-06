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
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@code document_renewed_event} (Documentación, G1): si el dueño es un vehículo, quita
 * {@code DOCUMENT:<previous_document_id>}, el bloqueo que causó el documento anterior.
 */
public class DocumentRenewedHandler extends VehicleEventHandler {

    /** Tipo de evento que atiende. */
    public static final String EVENT_TYPE = "document_renewed_event";

    private static final Logger LOG = LoggerFactory.getLogger(DocumentRenewedHandler.class);

    /**
     * Crea el consumidor.
     *
     * @param vehicles persistencia de vehículos
     * @param history persistencia del historial de estados
     * @param outbox registro de eventos en la misma transacción
     * @param clock reloj en GMT-5
     */
    public DocumentRenewedHandler(VehicleRepository vehicles, StatusHistoryRepository history, EventOutbox outbox,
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
        String previousDocumentId;
        try {
            if (!DocumentExpiredHandler.VEHICLE_OWNER.equals(EventData.text(event.data(), "owner_type"))) {
                return false;
            }
            vehicleId = EventData.uuid(event.data(), "owner_id");
            previousDocumentId = EventData.text(event.data(), "previous_document_id");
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
        if (!vehicle.removeBlocks(List.of(BlockType.DOCUMENT + ":" + previousDocumentId), now)) {
            LOG.info("Vehicle {} has no active block for document {} in {} (event_id {})",
                    vehicleId, previousDocumentId, EVENT_TYPE, event.eventId());
            return false;
        }
        if (vehicle.status() != previous) {
            saveStatusChange(vehicle, previous, StatusChangeCause.DOCUMENT_RENEWED, BlockType.DOCUMENT.name(),
                    VehicleEvents.BLOCK_REMOVED, previousDocumentId, now);
        } else {
            save(vehicle);
        }
        return true;
    }
}