package co.edu.univalle.fleetops.vehicles.infrastructure.web.controller;

import co.edu.univalle.fleetops.vehicles.application.port.in.GetVehicleHistoryUseCase;
import co.edu.univalle.fleetops.vehicles.infrastructure.web.dto.GatewayErrorResponse;
import co.edu.univalle.fleetops.vehicles.infrastructure.web.dto.VehicleHistoryResponse;
import co.edu.univalle.fleetops.vehicles.infrastructure.web.error.ApiErrorResponse;
import co.edu.univalle.fleetops.vehicles.infrastructure.web.error.InvalidVehicleIdException;
import co.edu.univalle.fleetops.vehicles.infrastructure.web.mapper.VehicleWebMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Historial de estados de un vehículo. Solo traduce HTTP al caso de uso. */
@RestController
@RequestMapping("/vehicles")
@Tag(name = "Vehicles")
public class VehicleHistoryController {

    private final GetVehicleHistoryUseCase getVehicleHistory;

    /**
     * Crea el controller con el puerto de entrada que usa.
     *
     * @param getVehicleHistory caso de uso de historial
     */
    public VehicleHistoryController(GetVehicleHistoryUseCase getVehicleHistory) {
        this.getVehicleHistory = getVehicleHistory;
    }

    /**
     * GET /vehicles/{id}/history: cambios de estado del vehículo, del más reciente al más antiguo y
     * paginados. Incluye los vehículos eliminados. Un id que no es UUID responde 404.
     *
     * @param id id tal como llegó en la ruta
     * @param page página desde 0; por defecto 0
     * @param size tamaño de página de 1 a 100; por defecto 20
     * @return 200 con la página del historial
     */
    @GetMapping("/{id}/history")
    @Operation(summary = "Historial de estados de un vehículo, del cambio más reciente al más antiguo",
            description = "Cada cambio trae su fecha, el estado anterior y el nuevo, la causa y el id de lo que "
                    + "lo originó (ruta, incidente, mantenimiento o documento). Incluye los vehículos "
                    + "eliminados, porque el historial sirve para auditoría. content vacío si la página no "
                    + "tiene cambios.")
    @ApiResponse(responseCode = "200", description = "Página del historial")
    @ApiResponse(responseCode = "400", description = "VALIDATION_ERROR: page o size inválidos",
            content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "VEHICLE_NOT_FOUND: no existe o el id no es UUID",
            content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    @ApiResponse(responseCode = "401", description = VehicleController.GATEWAY_401,
            content = @Content(schema = @Schema(implementation = GatewayErrorResponse.class)))
    @ApiResponse(responseCode = "403", description = VehicleController.GATEWAY_403_FLEET_ADMIN,
            content = @Content(schema = @Schema(implementation = GatewayErrorResponse.class)))
    @ApiResponse(responseCode = "503", description = "SERVICE_UNAVAILABLE: base de datos no disponible",
            content = @Content(schema = @Schema(implementation = ApiErrorResponse.class)))
    public VehicleHistoryResponse history(
            @PathVariable String id,
            @Parameter(description = "Página desde 0 (por defecto 0)")
            @RequestParam(required = false) String page,
            @Parameter(description = "Tamaño de página de 1 a 100 (por defecto 20)")
            @RequestParam(required = false) String size) {
        return VehicleWebMapper.toHistoryResponse(
                getVehicleHistory.execute(VehicleWebMapper.toHistoryQuery(parseId(id), page, size)));
    }

    private static UUID parseId(String rawId) {
        try {
            return VehicleWebMapper.parseUuid(rawId);
        } catch (IllegalArgumentException e) {
            throw new InvalidVehicleIdException(rawId);
        }
    }
}
