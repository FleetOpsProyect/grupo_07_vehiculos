package co.edu.univalle.fleetops.vehicles.infrastructure.web.filter;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.servlet.FilterChain;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ApiKeyFilterTest {

    private static final String KEYS = "gateway:gw-secret-123, assignments:as-secret-456";

    private final ObjectMapper mapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-02T15:00:00Z"), ZoneOffset.ofHours(-5));

    private ApiKeyFilter filter(String keys) {
        return new ApiKeyFilter(keys, mapper, clock);
    }

    private static MockHttpServletRequest request(String method, String path, String apiKey) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setRequestURI(path);
        if (apiKey != null) {
            request.addHeader(ApiKeyFilter.HEADER, apiKey);
        }
        return request;
    }

    @Test
    void withoutKeys_isDisabledAndLetsEveryRequestThrough() throws Exception {
        ApiKeyFilter filter = filter("");
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request("DELETE", "/vehicles/abc", null), response, chain);

        assertThat(filter.isEnabled()).isFalse();
        assertThat(chain.getRequest()).isNotNull();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void nullKeys_areTreatedAsEmpty() {
        assertThat(filter(null).isEnabled()).isFalse();
    }

    @Test
    void publicPaths_needNoKey() throws Exception {
        ApiKeyFilter filter = filter(KEYS);
        for (String path : new String[] {"/health", "/ready", "/swagger-ui.html", "/v3/api-docs", "/vehiclesx"}) {
            MockFilterChain chain = new MockFilterChain();
            filter.doFilter(request("GET", path, null), new MockHttpServletResponse(), chain);
            assertThat(chain.getRequest()).as(path).isNotNull();
        }
    }

    @Test
    void missingKey_returns401WithTheStandardErrorBody() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter(KEYS).doFilter(request("GET", "/vehicles", null), response, chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith("application/json");
        JsonNode body = mapper.readTree(response.getContentAsString());
        assertThat(body.path("code").asText()).isEqualTo("UNAUTHORIZED");
        assertThat(body.path("message").asText()).isEqualTo("Missing or invalid X-Api-Key");
        assertThat(body.path("path").asText()).isEqualTo("/vehicles");
        assertThat(body.path("timestamp").asText()).startsWith("2026-12-02T10:00").endsWith("-05:00");
        assertThat(body.has("errors")).isFalse();
    }

    @Test
    void blankKey_returns401() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter(KEYS).doFilter(request("GET", "/vehicles", "   "), response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void wrongKey_returns401OnSubPaths() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter(KEYS).doFilter(request("PUT", "/vehicles/abc/status", "not-a-key"), response, chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void validKey_passesAndLeavesTheClientInTheMdcOnlyDuringTheRequest() throws Exception {
        AtomicReference<String> clientSeen = new AtomicReference<>();
        FilterChain chain = (req, res) -> clientSeen.set(MDC.get(ApiKeyFilter.MDC_CLIENT));
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter(KEYS).doFilter(request("GET", "/vehicles/abc", " as-secret-456 "), response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(clientSeen.get()).isEqualTo("assignments");
        assertThat(MDC.get(ApiKeyFilter.MDC_CLIENT)).isNull();
    }

    @Test
    void malformedEntries_areIgnored() throws Exception {
        ApiKeyFilter filter = filter("no-separator, :no-client, no-key: , gateway:gw-secret-123");
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request("GET", "/vehicles", "gw-secret-123"), new MockHttpServletResponse(), chain);

        assertThat(filter.isEnabled()).isTrue();
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void onlyMalformedEntries_leaveTheFilterDisabled() {
        assertThat(filter("no-separator, :no-client").isEnabled()).isFalse();
    }
}
