package co.edu.univalle.fleetops.vehicles.infrastructure.web.filter;

import co.edu.univalle.fleetops.vehicles.infrastructure.web.error.ApiErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Exige una llave interna en {@code X-Api-Key} para todo {@code /vehicles}. Cada microservicio que
 * llama directo al EC2 tiene su propia llave, y el API Gateway envía la suya en sus integraciones.
 * {@code /health}, {@code /ready} y Swagger quedan públicos. Las llaves vienen de
 * {@code fleetops.security.api-keys} con el formato {@code cliente:llave,cliente:llave}; si está
 * vacío, el filtro no actúa (pruebas y local) y se avisa en el log al arrancar.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class ApiKeyFilter extends OncePerRequestFilter {

    /** Cabecera con la llave interna. */
    public static final String HEADER = "X-Api-Key";
    /** Clave del MDC con el nombre del cliente que llamó, para los logs. */
    public static final String MDC_CLIENT = "api_client";

    private static final Logger LOG = LoggerFactory.getLogger(ApiKeyFilter.class);
    private static final String PROTECTED_PATH = "/vehicles";

    private final Map<String, String> clientByKey;
    private final ObjectMapper mapper;
    private final Clock clock;

    /**
     * Crea el filtro.
     *
     * @param rawKeys llaves con el formato {@code cliente:llave}, separadas por coma
     * @param mapper serializador JSON de la aplicación
     * @param clock reloj en GMT-5 para el campo {@code timestamp}
     */
    public ApiKeyFilter(@Value("${fleetops.security.api-keys:}") String rawKeys, ObjectMapper mapper,
                        Clock clock) {
        this.clientByKey = parse(rawKeys);
        this.mapper = mapper;
        this.clock = clock;
        if (clientByKey.isEmpty()) {
            LOG.warn("API key protection is disabled: fleetops.security.api-keys is empty");
        } else {
            LOG.info("API key protection enabled for {} clients", clientByKey.size());
        }
    }

    /**
     * Indica si el filtro está activo, es decir, si hay al menos una llave configurada.
     *
     * @return {@code true} si se exige {@code X-Api-Key}
     */
    public boolean isEnabled() {
        return !clientByKey.isEmpty();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        boolean protectedPath = path.equals(PROTECTED_PATH) || path.startsWith(PROTECTED_PATH + "/");
        return !isEnabled() || !protectedPath;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        String client = clientFor(request.getHeader(HEADER));
        if (client == null) {
            LOG.warn("Rejected {} {}: missing or invalid {}", request.getMethod(), request.getRequestURI(), HEADER);
            reject(request, response);
            return;
        }
        MDC.put(MDC_CLIENT, client);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_CLIENT);
        }
    }

    private String clientFor(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        byte[] given = key.trim().getBytes(StandardCharsets.UTF_8);
        String found = null;
        // Se comparan todas las llaves en tiempo constante para no dar pistas por el tiempo de respuesta
        for (Map.Entry<String, String> entry : clientByKey.entrySet()) {
            if (MessageDigest.isEqual(given, entry.getKey().getBytes(StandardCharsets.UTF_8))) {
                found = entry.getValue();
            }
        }
        return found;
    }

    private void reject(HttpServletRequest request, HttpServletResponse response) throws IOException {
        ApiErrorResponse body = new ApiErrorResponse("UNAUTHORIZED", "Missing or invalid " + HEADER,
                OffsetDateTime.now(clock), request.getRequestURI(), null);
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        mapper.writeValue(response.getOutputStream(), body);
    }

    private static Map<String, String> parse(String rawKeys) {
        Map<String, String> keys = new LinkedHashMap<>();
        if (rawKeys == null || rawKeys.isBlank()) {
            return keys;
        }
        for (String entry : rawKeys.split(",")) {
            int separator = entry.indexOf(':');
            String client = separator > 0 ? entry.substring(0, separator).trim() : "";
            String key = separator > 0 ? entry.substring(separator + 1).trim() : "";
            if (client.isEmpty() || key.isEmpty()) {
                LOG.warn("Ignoring a malformed entry in fleetops.security.api-keys (expected client:key)");
                continue;
            }
            keys.put(key, client);
        }
        return keys;
    }
}
