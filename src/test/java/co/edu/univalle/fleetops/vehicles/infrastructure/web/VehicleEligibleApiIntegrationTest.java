package co.edu.univalle.fleetops.vehicles.infrastructure.web;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.edu.univalle.fleetops.vehicles.application.exception.DocumentServiceUnavailableException;
import co.edu.univalle.fleetops.vehicles.application.port.out.DocumentValidityPort;
import co.edu.univalle.fleetops.vehicles.infrastructure.support.PostgresIntegrationTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** GET /vehicles con valid_until, con PostgreSQL real; Documentación (G1) se simula. */
@AutoConfigureMockMvc
class VehicleEligibleApiIntegrationTest extends PostgresIntegrationTest {

    private static final String VEHICLE_BODY = """
            {"plate": "%s", "vehicle_type": "%s", "brand": "Toyota", "model": "Hilux",
             "year": 2023, "color": "White", "odometer_km": 15200}""";
    private static final LocalDate IN_A_MONTH = LocalDate.now(ZoneId.of("America/Bogota")).plusDays(30);

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbc;
    @MockitoBean
    private DocumentValidityPort documents;

    private UUID createVehicle(String plate, String vehicleType) throws Exception {
        String response = mvc.perform(post("/vehicles").contentType(MediaType.APPLICATION_JSON)
                        .content(VEHICLE_BODY.formatted(plate, vehicleType)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(response).get("vehicle_id").asText());
    }

    private void forceStatus(UUID vehicleId, String newStatus) {
        jdbc.update("UPDATE vehicle SET status = ? WHERE vehicle_id = ?", newStatus, vehicleId);
    }

    private void documentationConfirms(Set<UUID> valid) {
        when(documents.findVehiclesWithValidDocuments(anyList(), eq(IN_A_MONTH))).thenAnswer(call -> {
            Set<UUID> answer = new HashSet<>(call.<List<UUID>>getArgument(0));
            answer.retainAll(valid);
            return answer;
        });
    }

    @Test
    void eligible_returnsOnlyActiveVehiclesWithValidDocuments() throws Exception {
        UUID valid = createVehicle("ELG101", "PICKUP_TRUCK");
        createVehicle("ELG102", "PICKUP_TRUCK");
        UUID blocked = createVehicle("ELG103", "PICKUP_TRUCK");
        forceStatus(blocked, "BLOCKED");
        documentationConfirms(Set.of(valid, blocked));

        mvc.perform(get("/vehicles").param("valid_until", IN_A_MONTH.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].vehicle_id").value(valid.toString()))
                .andExpect(jsonPath("$.content[0].plate").value("ELG101"))
                .andExpect(jsonPath("$.content[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.truncated").value(false))
                .andExpect(jsonPath("$.page").doesNotExist())
                .andExpect(jsonPath("$.summary").doesNotExist());
    }

    @Test
    void eligible_withType_onlyAsksDocumentationAboutThatType() throws Exception {
        UUID car = createVehicle("ELG201", "CAR");
        UUID pickup = createVehicle("ELG202", "PICKUP_TRUCK");
        documentationConfirms(Set.of(car, pickup));

        mvc.perform(get("/vehicles").param("valid_until", IN_A_MONTH.toString()).param("type", "CAR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].plate", containsInAnyOrder("ELG201")))
                .andExpect(jsonPath("$.total").value(1));
        verify(documents).findVehiclesWithValidDocuments(List.of(car), IN_A_MONTH);
    }

    @Test
    void eligible_ignoresStatusPageAndSize() throws Exception {
        UUID valid = createVehicle("ELG301", "CAR");
        documentationConfirms(Set.of(valid));

        mvc.perform(get("/vehicles").param("valid_until", IN_A_MONTH.toString())
                        .param("status", "BLOCKED").param("page", "-1").param("size", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void eligible_pastDate_returns400OutOfRangeWithoutAskingDocumentation() throws Exception {
        String yesterday = LocalDate.now(ZoneId.of("America/Bogota")).minusDays(1).toString();

        mvc.perform(get("/vehicles").param("valid_until", yesterday))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("valid_until"))
                .andExpect(jsonPath("$.errors[0].code").value("OUT_OF_RANGE"));
        verifyNoInteractions(documents);
    }

    @Test
    void eligible_invalidDateAndType_reportsBothAs400() throws Exception {
        mvc.perform(get("/vehicles").param("valid_until", "2026-02-30").param("type", "BUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("type", "valid_until")))
                .andExpect(jsonPath("$.errors[*].code", containsInAnyOrder("INVALID_FORMAT", "INVALID_FORMAT")));
        verifyNoInteractions(documents);
    }

    @Test
    void eligible_emptyDate_returns400Required() throws Exception {
        mvc.perform(get("/vehicles").param("valid_until", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("valid_until"))
                .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));
    }

    @Test
    void eligible_documentationDown_returns503AndNoList() throws Exception {
        createVehicle("ELG401", "CAR");
        when(documents.findVehiclesWithValidDocuments(anyList(), eq(IN_A_MONTH)))
                .thenThrow(new DocumentServiceUnavailableException(new RuntimeException("timeout")));

        mvc.perform(get("/vehicles").param("valid_until", IN_A_MONTH.toString()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DOCUMENT_SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.content").doesNotExist());
    }

    @Test
    void list_withoutValidUntil_isStillThePaginatedList() throws Exception {
        createVehicle("ELG501", "CAR");

        mvc.perform(get("/vehicles"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.summary").exists());
        verifyNoInteractions(documents);
    }
}
