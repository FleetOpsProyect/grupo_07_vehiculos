package co.edu.univalle.fleetops.vehicles.application.usecase;

import co.edu.univalle.fleetops.vehicles.application.port.in.ListEligibleVehiclesUseCase;
import co.edu.univalle.fleetops.vehicles.application.port.out.DocumentValidityPort;
import co.edu.univalle.fleetops.vehicles.application.port.out.VehicleRepository;
import co.edu.univalle.fleetops.vehicles.application.query.ListEligibleVehiclesQuery;
import co.edu.univalle.fleetops.vehicles.application.result.EligibleVehiclesResult;
import co.edu.univalle.fleetops.vehicles.application.result.VehicleSummaryResult;
import co.edu.univalle.fleetops.vehicles.domain.exception.FieldError;
import co.edu.univalle.fleetops.vehicles.domain.exception.ValidationException;
import co.edu.univalle.fleetops.vehicles.domain.model.Vehicle;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Vehículos ACTIVE con documentos vigentes hasta una fecha. Valida que {@code valid_until} tenga formato
 * y no sea anterior a hoy en GMT-5 (400 {@code VALIDATION_ERROR}); luego consulta a Documentación por
 * lotes de 100 y entrega hasta 500. Si Documentación falla, la excepción sube y no se devuelve nada.
 */
public class ListEligibleVehiclesService implements ListEligibleVehiclesUseCase {

    private static final int BATCH_SIZE = 100;
    private static final int MAX_RESULTS = 500;

    private final VehicleRepository vehicles;
    private final DocumentValidityPort documents;
    private final Clock clock;

    /**
     * Crea el caso de uso con sus puertos.
     *
     * @param vehicles persistencia de vehículos
     * @param documents consulta de vigencia a Documentación
     * @param clock reloj en GMT-5 para saber qué día es hoy
     */
    public ListEligibleVehiclesService(VehicleRepository vehicles, DocumentValidityPort documents, Clock clock) {
        this.vehicles = vehicles;
        this.documents = documents;
        this.clock = clock;
    }

    @Override
    public EligibleVehiclesResult execute(ListEligibleVehiclesQuery query) {
        validate(query);
        List<Vehicle> candidates = vehicles.findActiveByType(query.type());
        Set<UUID> valid = new HashSet<>();
        for (int from = 0; from < candidates.size(); from += BATCH_SIZE) {
            List<UUID> batch = candidates.subList(from, Math.min(from + BATCH_SIZE, candidates.size()))
                    .stream().map(Vehicle::id).toList();
            valid.addAll(documents.findVehiclesWithValidDocuments(batch, query.validUntil()));
        }
        List<Vehicle> eligible = candidates.stream().filter(vehicle -> valid.contains(vehicle.id())).toList();
        List<VehicleSummaryResult> content = eligible.stream().limit(MAX_RESULTS)
                .map(VehicleSummaryResult::from).toList();
        return new EligibleVehiclesResult(content, eligible.size(), eligible.size() > MAX_RESULTS);
    }

    private void validate(ListEligibleVehiclesQuery query) {
        List<FieldError> errors = new ArrayList<>(query.preValidationErrors());
        LocalDate validUntil = query.validUntil();
        if (validUntil == null) {
            if (errors.isEmpty()) {
                errors.add(new FieldError("valid_until", "REQUIRED"));
            }
        } else if (validUntil.isBefore(LocalDate.now(clock))) {
            errors.add(new FieldError("valid_until", "OUT_OF_RANGE"));
        }
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
    }
}
