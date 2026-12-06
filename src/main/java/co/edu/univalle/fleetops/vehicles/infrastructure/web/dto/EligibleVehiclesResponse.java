package co.edu.univalle.fleetops.vehicles.infrastructure.web.dto;

import java.util.List;

/**
 * Respuesta de GET /vehicles con {@code valid_until}: vehículos aptos para asignar, sin paginar.
 *
 * @param content vehículos ACTIVE con documentos vigentes, hasta 500
 * @param total cantidad de vehículos aptos encontrados, antes de recortar
 * @param truncated {@code true} si había más de 500 y se recortó la lista
 */
public record EligibleVehiclesResponse(List<VehicleSummaryResponse> content, long total, boolean truncated) {
}
