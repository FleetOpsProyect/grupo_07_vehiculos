package co.edu.univalle.fleetops.vehicles.application.usecase;

import co.edu.univalle.fleetops.vehicles.application.port.in.GetVehicleHistoryUseCase;
import co.edu.univalle.fleetops.vehicles.application.port.out.StatusHistoryRepository;
import co.edu.univalle.fleetops.vehicles.application.port.out.VehicleRepository;
import co.edu.univalle.fleetops.vehicles.application.query.VehicleHistoryQuery;
import co.edu.univalle.fleetops.vehicles.application.result.PageResult;
import co.edu.univalle.fleetops.vehicles.application.result.StatusHistoryItemResult;
import co.edu.univalle.fleetops.vehicles.application.result.VehicleHistoryResult;
import co.edu.univalle.fleetops.vehicles.domain.exception.FieldError;
import co.edu.univalle.fleetops.vehicles.domain.exception.ValidationException;
import co.edu.univalle.fleetops.vehicles.domain.exception.VehicleNotFoundException;
import co.edu.univalle.fleetops.vehicles.domain.model.Vehicle;
import java.util.ArrayList;
import java.util.List;

/**
 * Historial de estados de un vehículo, del cambio más reciente al más antiguo. Incluye los vehículos
 * eliminados, porque el historial sirve para auditoría. Solo lee la base propia: no llama a otros servicios.
 */
public class GetVehicleHistoryService implements GetVehicleHistoryUseCase {

    private static final int MAX_PAGE_SIZE = 100;
    private static final String OUT_OF_RANGE = "OUT_OF_RANGE";

    private final VehicleRepository vehicles;
    private final StatusHistoryRepository history;

    /**
     * Crea el caso de uso con sus puertos.
     *
     * @param vehicles persistencia de vehículos
     * @param history persistencia del historial
     */
    public GetVehicleHistoryService(VehicleRepository vehicles, StatusHistoryRepository history) {
        this.vehicles = vehicles;
        this.history = history;
    }

    @Override
    public VehicleHistoryResult execute(VehicleHistoryQuery query) {
        validate(query);
        Vehicle vehicle = vehicles.findById(query.vehicleId())
                .orElseThrow(() -> new VehicleNotFoundException(query.vehicleId()));
        PageResult<StatusHistoryItemResult> page = history
                .findByVehicle(vehicle.id(), query.page(), query.size())
                .map(StatusHistoryItemResult::from);
        return new VehicleHistoryResult(vehicle.id(), vehicle.plate(), page.content(), page.page(), page.size(),
                page.total());
    }

    private static void validate(VehicleHistoryQuery query) {
        List<FieldError> errors = new ArrayList<>(query.preValidationErrors());
        if (query.page() < 0) {
            errors.add(new FieldError("page", OUT_OF_RANGE));
        }
        if (query.size() < 1 || query.size() > MAX_PAGE_SIZE) {
            errors.add(new FieldError("size", OUT_OF_RANGE));
        }
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
    }
}
