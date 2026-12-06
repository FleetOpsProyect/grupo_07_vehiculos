package co.edu.univalle.fleetops.vehicles.infrastructure.web.dto;

/**
 * Cuerpo de los 401 y 403 que responde el API Gateway del curso antes de llegar a este servicio.
 * Solo se usa para documentarlos en Swagger: no sigue el formato de {@code ApiErrorResponse}.
 *
 * @param message {@code Unauthorized} o {@code Forbidden}
 */
public record GatewayErrorResponse(String message) {
}
