package co.edu.univalle.fleetops.vehicles.infrastructure.web.filter;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class SecurityHeadersFilterTest {

    private final SecurityHeadersFilter filter = new SecurityHeadersFilter();

    private MockHttpServletResponse filter(String path) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        assertThat(chain.getRequest()).isSameAs(request);
        return response;
    }

    @Test
    void apiResponse_getsAllSecurityHeadersAndStrictCsp() throws Exception {
        MockHttpServletResponse response = filter("/vehicles");

        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getHeader("X-Frame-Options")).isEqualTo("DENY");
        assertThat(response.getHeader("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(response.getHeader("Permissions-Policy")).isEqualTo(SecurityHeadersFilter.PERMISSIONS_POLICY);
        assertThat(response.getHeader("Cross-Origin-Resource-Policy")).isEqualTo("same-origin");
        assertThat(response.getHeader("Cross-Origin-Opener-Policy")).isEqualTo("same-origin");
        assertThat(response.getHeader("Cross-Origin-Embedder-Policy")).isEqualTo("require-corp");
        assertThat(response.getHeader("Content-Security-Policy")).isEqualTo(SecurityHeadersFilter.API_CSP);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/swagger-ui.html", "/swagger-ui/index.html", "/v3/api-docs",
        "/v3/api-docs/swagger-config"})
    void swaggerPaths_getTheSameOriginCsp(String path) throws Exception {
        MockHttpServletResponse response = filter(path);

        assertThat(response.getHeader("Content-Security-Policy")).isEqualTo(SecurityHeadersFilter.SWAGGER_CSP);
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    }

    @Test
    void unknownPath_stillGetsTheStrictCsp() throws Exception {
        MockHttpServletResponse response = filter("/robots.txt");

        assertThat(response.getHeader("Content-Security-Policy")).isEqualTo(SecurityHeadersFilter.API_CSP);
    }
}
