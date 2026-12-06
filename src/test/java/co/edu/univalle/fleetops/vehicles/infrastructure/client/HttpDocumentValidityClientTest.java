package co.edu.univalle.fleetops.vehicles.infrastructure.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.edu.univalle.fleetops.vehicles.application.exception.DocumentServiceUnavailableException;
import co.edu.univalle.fleetops.vehicles.infrastructure.web.filter.CorrelationIdFilter;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.web.client.RestClient;

/** Cliente de Documentación (G1) contra un servidor HTTP real de la JDK, con tiempos cortos. */
class HttpDocumentValidityClientTest {

    private static final long TIMEOUT_MS = 300;
    private static final LocalDate VALID_UNTIL = LocalDate.of(2026, 12, 31);
    private static final UUID FIRST = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID SECOND = UUID.fromString("7d2e9f10-4b6a-4c8e-9a1b-2c3d4e5f6a7b");
    private static final String ONE_ELIGIBLE = """
            {"page": 0, "size": 100, "total_elements": 1, "total_pages": 1,
             "data": [{"owner_id": "%s", "license_plate": "ABC123", "full_name": null,
                       "documents": [{"document_type": "SOAT", "expiration_date": "2027-09-30"}]}]}"""
            .formatted(FIRST);

    private HttpServer server;
    private HttpDocumentValidityClient client;
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> receivedPath = new AtomicReference<>();
    private final AtomicReference<String> receivedQuery = new AtomicReference<>();
    private final AtomicReference<String> receivedCorrelation = new AtomicReference<>();
    private volatile int status;
    private volatile String body;
    private volatile long delayMs;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/documents/validity-check", this::answer);
        server.start();
        client = newClient(5, 60_000);
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        MDC.remove(CorrelationIdFilter.MDC_KEY);
    }

    private HttpDocumentValidityClient newClient(int failures, long waitMs) {
        return new HttpDocumentValidityClient(RestClient.builder(), baseUrl(), TIMEOUT_MS, failures, waitMs);
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private void answer(HttpExchange exchange) throws IOException {
        calls.incrementAndGet();
        receivedPath.set(exchange.getRequestURI().getPath());
        receivedQuery.set(exchange.getRequestURI().getQuery());
        receivedCorrelation.set(exchange.getRequestHeaders().getFirst(CorrelationIdFilter.HEADER));
        if (delayMs > 0) {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private void respond(int newStatus, String newBody) {
        this.status = newStatus;
        this.body = newBody;
    }

    @Test
    void find_okResponse_returnsTheOwnerIdsAndSendsTheContractQuery() {
        respond(200, ONE_ELIGIBLE);

        Set<UUID> valid = client.findVehiclesWithValidDocuments(List.of(FIRST, SECOND), VALID_UNTIL);

        assertThat(valid).containsExactly(FIRST);
        assertThat(receivedPath.get()).isEqualTo("/documents/validity-check");
        assertThat(receivedQuery.get()).isEqualTo("owner_type=VEHICLE&valid_until=2026-12-31&owner_ids="
                + FIRST + "," + SECOND + "&page=0&size=100");
    }

    @Test
    void find_noEligibleVehicles_returnsAnEmptySet() {
        respond(200, "{\"page\": 0, \"size\": 100, \"total_elements\": 0, \"total_pages\": 0, \"data\": []}");

        assertThat(client.findVehiclesWithValidDocuments(List.of(FIRST), VALID_UNTIL)).isEmpty();
    }

    @Test
    void find_noIds_returnsEmptyWithoutCallingDocumentation() {
        assertThat(client.findVehiclesWithValidDocuments(List.of(), VALID_UNTIL)).isEmpty();
        assertThat(calls.get()).isZero();
    }

    @Test
    void find_moreThan100Ids_isRejectedBeforeCalling() {
        List<UUID> ids = IntStream.range(0, 101).mapToObj(i -> UUID.randomUUID()).toList();

        assertThatThrownBy(() -> client.findVehiclesWithValidDocuments(ids, VALID_UNTIL))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(calls.get()).isZero();
    }

    @Test
    void find_withCorrelationIdInTheRequest_forwardsIt() {
        respond(200, ONE_ELIGIBLE);
        MDC.put(CorrelationIdFilter.MDC_KEY, "6f1c2b7e-3d4a-4b5c-9d6e-7f8a9b0c1d2e");

        client.findVehiclesWithValidDocuments(List.of(FIRST), VALID_UNTIL);

        assertThat(receivedCorrelation.get()).isEqualTo("6f1c2b7e-3d4a-4b5c-9d6e-7f8a9b0c1d2e");
    }

    @Test
    void find_withoutCorrelationId_sendsNoHeader() {
        respond(200, ONE_ELIGIBLE);

        client.findVehiclesWithValidDocuments(List.of(FIRST), VALID_UNTIL);

        assertThat(receivedCorrelation.get()).isNull();
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 422, 500, 503})
    void find_errorStatus_isUnavailable(int errorStatus) {
        respond(errorStatus, "{\"title\": \"error\"}");

        assertThatThrownBy(() -> client.findVehiclesWithValidDocuments(List.of(FIRST), VALID_UNTIL))
                .isInstanceOf(DocumentServiceUnavailableException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{}",
        "{\"data\": {}}",
        "{\"data\": [{\"license_plate\": \"ABC123\"}]}",
        "{\"data\": [{\"owner_id\": 42}]}",
        "{\"data\": [{\"owner_id\": \"not-a-uuid\"}]}",
        "null"
    })
    void find_invalidBody_isUnavailable(String invalidBody) {
        respond(200, invalidBody);

        assertThatThrownBy(() -> client.findVehiclesWithValidDocuments(List.of(FIRST), VALID_UNTIL))
                .isInstanceOf(DocumentServiceUnavailableException.class);
    }

    @Test
    void find_slowerThanTheTimeout_isUnavailable() {
        respond(200, ONE_ELIGIBLE);
        delayMs = TIMEOUT_MS * 3;

        assertThatThrownBy(() -> client.findVehiclesWithValidDocuments(List.of(FIRST), VALID_UNTIL))
                .isInstanceOf(DocumentServiceUnavailableException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void find_withoutConfiguredUrl_isUnavailableWithoutCalling(String blankUrl) {
        var unconfigured = new HttpDocumentValidityClient(RestClient.builder(), blankUrl, TIMEOUT_MS, 5, 60_000);

        assertThatThrownBy(() -> unconfigured.findVehiclesWithValidDocuments(List.of(FIRST), VALID_UNTIL))
                .isInstanceOf(DocumentServiceUnavailableException.class);
        assertThat(calls.get()).isZero();
    }

    @Test
    void find_nullUrl_isUnavailable() {
        var unconfigured = new HttpDocumentValidityClient(RestClient.builder(), null, TIMEOUT_MS, 5, 60_000);

        assertThatThrownBy(() -> unconfigured.findVehiclesWithValidDocuments(List.of(FIRST), VALID_UNTIL))
                .isInstanceOf(DocumentServiceUnavailableException.class);
    }

    @Test
    void circuit_afterConsecutiveFailures_opensAndStopsCallingDocumentation() {
        client = newClient(2, 60_000);
        respond(500, "{}");

        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> client.findVehiclesWithValidDocuments(List.of(FIRST), VALID_UNTIL))
                    .isInstanceOf(DocumentServiceUnavailableException.class);
        }
        assertThat(client.circuitState()).isEqualTo(CircuitBreaker.State.OPEN);

        respond(200, ONE_ELIGIBLE);
        assertThatThrownBy(() -> client.findVehiclesWithValidDocuments(List.of(FIRST), VALID_UNTIL))
                .isInstanceOf(DocumentServiceUnavailableException.class);
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void circuit_afterTheWait_letsATrialCallThroughAndClosesWhenItWorks() throws InterruptedException {
        client = newClient(2, 200);
        respond(500, "{}");
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> client.findVehiclesWithValidDocuments(List.of(FIRST), VALID_UNTIL))
                    .isInstanceOf(DocumentServiceUnavailableException.class);
        }

        Thread.sleep(400);
        respond(200, ONE_ELIGIBLE);

        assertThat(client.findVehiclesWithValidDocuments(List.of(FIRST), VALID_UNTIL)).containsExactly(FIRST);
        assertThat(client.circuitState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void circuit_aSuccessBetweenFailures_keepsItClosed() {
        client = newClient(2, 60_000);
        respond(500, "{}");
        assertThatThrownBy(() -> client.findVehiclesWithValidDocuments(List.of(FIRST), VALID_UNTIL))
                .isInstanceOf(DocumentServiceUnavailableException.class);
        respond(200, ONE_ELIGIBLE);
        client.findVehiclesWithValidDocuments(List.of(FIRST), VALID_UNTIL);
        respond(500, "{}");
        assertThatThrownBy(() -> client.findVehiclesWithValidDocuments(List.of(FIRST), VALID_UNTIL))
                .isInstanceOf(DocumentServiceUnavailableException.class);

        assertThat(client.circuitState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }
}
