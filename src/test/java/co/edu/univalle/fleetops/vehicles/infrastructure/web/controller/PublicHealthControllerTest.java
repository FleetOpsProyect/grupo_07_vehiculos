package co.edu.univalle.fleetops.vehicles.infrastructure.web.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.http.ResponseEntity;

class PublicHealthControllerTest {

    private final HealthEndpoint healthEndpoint = mock(HealthEndpoint.class);
    private final PublicHealthController controller = new PublicHealthController(healthEndpoint);

    @Test
    void health_whenUp_returns200WithOnlyTheStatus() {
        when(healthEndpoint.health()).thenReturn(Health.up().withDetail("database", "PostgreSQL").build());

        ResponseEntity<Map<String, String>> response = controller.health();

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).containsExactly(Map.entry("status", "UP"));
    }

    @Test
    void health_whenDown_returns503WithoutDetails() {
        when(healthEndpoint.health()).thenReturn(Health.down().withDetail("error", "secret").build());

        ResponseEntity<Map<String, String>> response = controller.health();

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody()).containsExactly(Map.entry("status", "DOWN"));
    }
}
