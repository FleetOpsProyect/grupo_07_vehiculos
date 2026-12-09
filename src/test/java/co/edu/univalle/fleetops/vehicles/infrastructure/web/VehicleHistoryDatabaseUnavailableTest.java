package co.edu.univalle.fleetops.vehicles.infrastructure.web;

import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.edu.univalle.fleetops.vehicles.application.port.in.GetVehicleHistoryUseCase;
import co.edu.univalle.fleetops.vehicles.infrastructure.web.controller.VehicleHistoryController;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(VehicleHistoryController.class)
class VehicleHistoryDatabaseUnavailableTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private GetVehicleHistoryUseCase getVehicleHistory;

    @TestConfiguration
    static class ClockConfig {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-12-08T22:00:00-05:00"), ZoneOffset.ofHours(-5));
        }
    }

    @Test
    void history_databaseDown_returns503WithoutStatusField() throws Exception {
        String path = "/vehicles/3fa85f64-5717-4562-b3fc-2c963f66afa6/history";
        String correlationId = "6f1c2b7e-3d4a-4b5c-9d6e-7f8a9b0c1d2e";
        when(getVehicleHistory.execute(any()))
                .thenThrow(new DataAccessResourceFailureException("Connection refused"));

        mvc.perform(get(path).header("X-Correlation-Id", correlationId))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("X-Correlation-Id", correlationId))
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.path").value(path))
                .andExpect(jsonPath("$.timestamp", matchesPattern(".*-05:00$")))
                .andExpect(jsonPath("$.status").doesNotExist());
    }
}
