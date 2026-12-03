package co.edu.univalle.fleetops.vehicles.infrastructure.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.Map;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.actuate.health.Status;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /health} en el puerto de la API. En producción el actuator vive en el puerto de
 * administración (18001, cerrado al público), así que en el 8085 la ruta no existía y otros grupos
 * recibían 500. Aquí solo se publica el estado, sin los detalles de los componentes. En local y en
 * las pruebas el actuator comparte puerto y atiende {@code /health} antes que este controlador.
 */
@RestController
public class PublicHealthController {

    private final HealthEndpoint healthEndpoint;

    /**
     * Crea el controlador.
     *
     * @param healthEndpoint endpoint de salud del actuator
     */
    public PublicHealthController(HealthEndpoint healthEndpoint) {
        this.healthEndpoint = healthEndpoint;
    }

    /**
     * Estado general del servicio, sin detalles internos.
     *
     * @return 200 con {@code {"status":"UP"}}, o 503 con el estado si no está UP
     */
    @GetMapping("/health")
    @Operation(summary = "Estado del servicio (UP o DOWN), sin detalles internos")
    @ApiResponse(responseCode = "200", description = "Servicio arriba")
    @ApiResponse(responseCode = "503", description = "Servicio o base de datos caídos")
    public ResponseEntity<Map<String, String>> health() {
        Status status = healthEndpoint.health().getStatus();
        HttpStatus code = Status.UP.equals(status) ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(code).body(Map.of("status", status.getCode()));
    }
}
