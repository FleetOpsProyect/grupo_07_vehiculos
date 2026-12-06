package co.edu.univalle.fleetops.vehicles.infrastructure.client;

import co.edu.univalle.fleetops.vehicles.application.exception.DocumentServiceUnavailableException;
import co.edu.univalle.fleetops.vehicles.application.port.out.DocumentValidityPort;
import co.edu.univalle.fleetops.vehicles.infrastructure.web.filter.CorrelationIdFilter;
import com.fasterxml.jackson.databind.JsonNode;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Cliente HTTP de Documentación (G1): {@code GET /documents/validity-check} con
 * {@code owner_type=VEHICLE}. Envía hasta 100 ids por llamada y solo lee {@code data[].owner_id}.
 * Cualquier falla (sin URL, sin conexión, más del tiempo máximo, respuesta distinta de 2xx o sin un
 * {@code data} válido) se trata como servicio no disponible, para no devolver nunca vehículos sin
 * validar. Un circuit breaker deja de llamar a Documentación tras varios fallos seguidos y responde
 * de inmediato mientras está abierto. Reenvía el {@code X-Correlation-Id}.
 */
@Component
public class HttpDocumentValidityClient implements DocumentValidityPort {

    /** Nombre del circuit breaker, visible en los logs. */
    static final String CIRCUIT_NAME = "documents";

    private static final Logger LOG = LoggerFactory.getLogger(HttpDocumentValidityClient.class);
    private static final String PATH = "/documents/validity-check";
    private static final int MAX_IDS = 100;

    private final RestClient restClient;
    private final boolean configured;
    private final CircuitBreaker circuitBreaker;

    /**
     * Crea el cliente con la URL de Documentación, el tiempo máximo y el circuit breaker.
     *
     * @param builder constructor de {@link RestClient} de Spring Boot
     * @param baseUrl URL de Documentación, por ejemplo {@code https://fleetops-documentacion.duckdns.org}
     * @param timeoutMs tiempo máximo para conectar y, aparte, para leer la respuesta
     * @param failures fallos seguidos que abren el circuito
     * @param waitMs tiempo que el circuito queda abierto antes de dejar pasar una llamada de prueba
     */
    public HttpDocumentValidityClient(RestClient.Builder builder,
            @Value("${fleetops.services.documents.url:}") String baseUrl,
            @Value("${fleetops.services.documents.timeout-ms:2000}") long timeoutMs,
            @Value("${fleetops.services.documents.circuit-breaker.failures:5}") int failures,
            @Value("${fleetops.services.documents.circuit-breaker.wait-ms:30000}") long waitMs) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(timeoutMs));
        requestFactory.setReadTimeout(Duration.ofMillis(timeoutMs));
        this.configured = baseUrl != null && !baseUrl.isBlank();
        RestClient.Builder configuredBuilder = builder.requestFactory(requestFactory);
        if (configured) {
            configuredBuilder = configuredBuilder.baseUrl(baseUrl.strip());
        }
        this.restClient = configuredBuilder.build();
        this.circuitBreaker = CircuitBreaker.of(CIRCUIT_NAME, CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(failures)
                .minimumNumberOfCalls(failures)
                .failureRateThreshold(100f)
                .waitDurationInOpenState(Duration.ofMillis(waitMs))
                .permittedNumberOfCallsInHalfOpenState(1)
                .build());
        this.circuitBreaker.getEventPublisher().onStateTransition(event ->
                LOG.warn("Documents circuit breaker {}", event.getStateTransition()));
    }

    @Override
    public Set<UUID> findVehiclesWithValidDocuments(List<UUID> vehicleIds, LocalDate validUntil) {
        if (vehicleIds.isEmpty()) {
            return Set.of();
        }
        if (vehicleIds.size() > MAX_IDS) {
            throw new IllegalArgumentException("At most " + MAX_IDS + " vehicle ids per call");
        }
        try {
            return circuitBreaker.executeSupplier(() -> call(vehicleIds, validUntil));
        } catch (CallNotPermittedException open) {
            LOG.warn("Documents circuit is open; validity not checked for {} vehicles", vehicleIds.size());
            throw new DocumentServiceUnavailableException(open);
        }
    }

    /**
     * Estado actual del circuito, para las pruebas y el diagnóstico.
     *
     * @return CLOSED, OPEN o HALF_OPEN
     */
    public CircuitBreaker.State circuitState() {
        return circuitBreaker.getState();
    }

    private Set<UUID> call(List<UUID> vehicleIds, LocalDate validUntil) {
        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        try {
            if (!configured) {
                throw new IllegalStateException("DOCUMENTS_SERVICE_URL is not configured");
            }
            String ids = vehicleIds.stream().map(UUID::toString).collect(Collectors.joining(","));
            JsonNode body = restClient.get()
                    .uri(uri -> uri.path(PATH)
                            .queryParam("owner_type", "VEHICLE")
                            .queryParam("valid_until", validUntil)
                            .queryParam("owner_ids", ids)
                            .queryParam("page", 0)
                            .queryParam("size", MAX_IDS)
                            .build())
                    .headers(headers -> {
                        if (correlationId != null) {
                            headers.set(CorrelationIdFilter.HEADER, correlationId);
                        }
                    })
                    .retrieve()
                    .body(JsonNode.class);
            return readOwnerIds(body);
        } catch (RestClientException | IllegalStateException | IllegalArgumentException error) {
            LOG.warn("Documents service could not be checked for {} vehicles: {}", vehicleIds.size(),
                    error.toString());
            throw new DocumentServiceUnavailableException(error);
        }
    }

    private static Set<UUID> readOwnerIds(JsonNode body) {
        JsonNode data = body == null ? null : body.get("data");
        if (data == null || !data.isArray()) {
            throw new IllegalStateException("Documents response without a data array");
        }
        Set<UUID> ids = new HashSet<>();
        for (JsonNode owner : data) {
            JsonNode ownerId = owner.get("owner_id");
            if (ownerId == null || !ownerId.isTextual()) {
                throw new IllegalStateException("Documents response item without owner_id");
            }
            ids.add(UUID.fromString(ownerId.asText()));
        }
        return ids;
    }
}
