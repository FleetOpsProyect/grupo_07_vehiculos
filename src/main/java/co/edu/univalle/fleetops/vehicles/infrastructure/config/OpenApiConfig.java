package co.edu.univalle.fleetops.vehicles.infrastructure.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Metadatos de Swagger (UI en {@code /swagger-ui.html}), con la llave {@code X-Api-Key} en "Authorize". */
@Configuration
public class OpenApiConfig {

    /** Nombre del esquema de seguridad de la llave interna. */
    public static final String API_KEY_SCHEME = "apiKey";

    /**
     * Describe la API de Vehículos.
     *
     * @return la definición base de OpenAPI
     */
    @Bean
    public OpenAPI vehiclesOpenApi() {
        SecurityScheme apiKey = new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                .in(SecurityScheme.In.HEADER).name("X-Api-Key")
                .description("Llave interna del microservicio o del API Gateway");
        return new OpenAPI().info(new Info().title("MS Vehículos (G7) - FleetOps").version("1.0.0")
                        .description("Dueño del parque automotor: datos, estado operativo y odómetro oficial."))
                .components(new Components().addSecuritySchemes(API_KEY_SCHEME, apiKey))
                .addSecurityItem(new SecurityRequirement().addList(API_KEY_SCHEME));
    }

    /**
     * Fuerza a Swagger a documentar los esquemas usando la estrategia snake_case de Jackson.
     *
     * @param objectMapper mapper configurado por Spring Boot
     * @return resolvedor de modelos para OpenAPI
     */
    @Bean
    public ModelResolver modelResolver(ObjectMapper objectMapper) {
        return new ModelResolver(objectMapper);
    }
}