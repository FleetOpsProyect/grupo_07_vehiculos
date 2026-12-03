package co.edu.univalle.fleetops.vehicles.infrastructure.web.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Agrega las cabeceras de seguridad a todas las respuestas, también a los 401 y a los errores
 * (hallazgos de ZAP: X-Content-Type-Options, anti-clickjacking, CSP, Permissions-Policy y las
 * políticas Cross-Origin). La API solo devuelve JSON, así que su CSP no permite cargar nada; Swagger
 * UI necesita sus propios scripts y estilos, por eso sus rutas llevan una CSP limitada al mismo origen.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SecurityHeadersFilter extends OncePerRequestFilter {

    /** CSP de la API: no carga recursos y no se puede mostrar dentro de un iframe. */
    static final String API_CSP = "default-src 'none'; frame-ancestors 'none'";
    /** CSP de Swagger UI: solo recursos del mismo origen (los estilos en línea son de la librería). */
    static final String SWAGGER_CSP = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
            + "img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'";
    /** Funciones del navegador que la API no usa. */
    static final String PERMISSIONS_POLICY = "camera=(), microphone=(), geolocation=(), payment=(), usb=()";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Permissions-Policy", PERMISSIONS_POLICY);
        response.setHeader("Cross-Origin-Resource-Policy", "same-origin");
        response.setHeader("Cross-Origin-Opener-Policy", "same-origin");
        response.setHeader("Cross-Origin-Embedder-Policy", "require-corp");
        response.setHeader("Content-Security-Policy", isSwagger(request.getRequestURI()) ? SWAGGER_CSP : API_CSP);
        chain.doFilter(request, response);
    }

    private static boolean isSwagger(String path) {
        return path.startsWith("/swagger-ui") || path.startsWith("/v3/api-docs");
    }
}
