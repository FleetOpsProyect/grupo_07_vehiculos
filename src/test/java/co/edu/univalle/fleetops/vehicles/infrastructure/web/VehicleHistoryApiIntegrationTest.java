package co.edu.univalle.fleetops.vehicles.infrastructure.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.edu.univalle.fleetops.vehicles.infrastructure.support.PostgresIntegrationTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
class VehicleHistoryApiIntegrationTest extends PostgresIntegrationTest {

    private static final String VEHICLE_BODY = """
            {"plate": "%s", "vehicle_type": "CAR", "brand": "Toyota", "model": "Corolla",
             "year": 2023, "odometer_km": 1000}""";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbc;

    private String createVehicle(String plate) throws Exception {
        String response = mvc.perform(post("/vehicles").contentType(MediaType.APPLICATION_JSON)
                        .content(VEHICLE_BODY.formatted(plate)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("vehicle_id").asText();
    }

    private void addChange(String vehicleId, String from, String to, String cause, String sourceId, String at) {
        jdbc.update("INSERT INTO status_history (history_id, vehicle_id, from_status, to_status, cause, source_id, "
                        + "changed_at) VALUES (?, ?::uuid, ?, ?, ?, ?, ?)", UUID.randomUUID(), vehicleId, from, to,
                cause, sourceId, Timestamp.from(Instant.parse(at)));
    }

    @Test
    void history_newVehicle_returnsTheCreationWithContractShape() throws Exception {
        String id = createVehicle("HIS001");

        mvc.perform(get("/vehicles/" + id + "/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicle_id").value(id))
                .andExpect(jsonPath("$.plate").value("HIS001"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].changed_at", matchesPattern(".*-05:00$")))
                .andExpect(jsonPath("$.content[0].from_status").isEmpty())
                .andExpect(jsonPath("$.content[0].to_status").value("ACTIVE"))
                .andExpect(jsonPath("$.content[0].cause").value("VEHICLE_CREATED"));
    }

    @Test
    void history_severalChanges_comeNewestFirstAndPaged() throws Exception {
        String id = createVehicle("HIS002");
        addChange(id, "ACTIVE", "IN_MAINTENANCE", "MAINTENANCE_STARTED", "mnt-1", "2099-01-01T10:00:00Z");
        addChange(id, "IN_MAINTENANCE", "ACTIVE", "MAINTENANCE_COMPLETED", "mnt-1", "2099-01-02T10:00:00Z");

        mvc.perform(get("/vehicles/" + id + "/history").param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].cause").value("MAINTENANCE_COMPLETED"))
                .andExpect(jsonPath("$.content[0].from_status").value("IN_MAINTENANCE"))
                .andExpect(jsonPath("$.content[0].source_id").value("mnt-1"))
                .andExpect(jsonPath("$.content[1].cause").value("MAINTENANCE_STARTED"));
        mvc.perform(get("/vehicles/" + id + "/history").param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].cause").value("VEHICLE_CREATED"));
        mvc.perform(get("/vehicles/" + id + "/history").param("page", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.content", empty()));
    }

    @Test
    void history_deletedVehicle_isStillReturnedForAudit() throws Exception {
        String id = createVehicle("HIS003");
        jdbc.update("UPDATE vehicle SET deleted = TRUE, status = 'DELETED' WHERE vehicle_id = ?::uuid", id);

        mvc.perform(get("/vehicles/" + id + "/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plate").value("HIS003"))
                .andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void history_unknownVehicle_returns404() throws Exception {
        String id = UUID.randomUUID().toString();

        mvc.perform(get("/vehicles/" + id + "/history"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VEHICLE_NOT_FOUND"))
                .andExpect(jsonPath("$.path").value("/vehicles/" + id + "/history"));
    }

    @Test
    void history_idThatIsNotUuid_returns404() throws Exception {
        mvc.perform(get("/vehicles/not-a-uuid/history"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VEHICLE_NOT_FOUND"));
    }

    @Test
    void history_pageAndSizeOutOfRange_returns400WithBothFields() throws Exception {
        String id = createVehicle("HIS004");

        mvc.perform(get("/vehicles/" + id + "/history").param("page", "-1").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.timestamp", matchesPattern(".*-05:00$")))
                .andExpect(jsonPath("$.errors", hasSize(2)))
                .andExpect(jsonPath("$.errors[0].field").value("page"))
                .andExpect(jsonPath("$.errors[0].code").value("OUT_OF_RANGE"))
                .andExpect(jsonPath("$.errors[1].field").value("size"))
                .andExpect(jsonPath("$.errors[1].code").value("OUT_OF_RANGE"));
    }

    @Test
    void history_pageThatIsNotInteger_returns400InvalidFormat() throws Exception {
        String id = createVehicle("HIS005");

        mvc.perform(get("/vehicles/" + id + "/history").param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("page"))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_FORMAT"));
    }

    @Test
    void openApi_documentsTheHistoryRouteWithGatewayErrors() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/vehicles/{id}/history'].get.responses['404']").exists())
                .andExpect(jsonPath("$.paths['/vehicles/{id}/history'].get.responses['403'].description",
                        containsString("FLEET_ADMIN")));
    }
}
