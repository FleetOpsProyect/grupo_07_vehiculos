package co.edu.univalle.fleetops.vehicles.infrastructure.web.error;

import co.edu.univalle.fleetops.vehicles.application.exception.ConcurrentVehicleUpdateException;
import co.edu.univalle.fleetops.vehicles.domain.exception.DomainException;
import co.edu.univalle.fleetops.vehicles.domain.exception.ValidationException;
import com.fasterxml.jackson.databind.JsonMappingException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Traduce las excepciones al formato de error del contrato. Los códigos HTTP salen de la tabla de abajo. */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final Map<String, HttpStatus> STATUS_BY_CODE = Map.of(
            "VALIDATION_ERROR", HttpStatus.BAD_REQUEST,
            "VEHICLE_NOT_FOUND", HttpStatus.NOT_FOUND,
            "PLATE_ALREADY_EXISTS", HttpStatus.CONFLICT,
            "INVALID_STATUS_TRANSITION", HttpStatus.CONFLICT,
            "VEHICLE_HAS_ACTIVE_ASSIGNMENTS", HttpStatus.CONFLICT,
            "STATUS_NOT_ALLOWED", HttpStatus.UNPROCESSABLE_ENTITY,
            "DOCUMENT_SERVICE_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE,
            "ASSIGNMENT_SERVICE_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE);

    private final Clock clock;

    /**
     * Crea el manejador.
     *
     * @param clock reloj en GMT-5 para el campo {@code timestamp}
     */
    public GlobalExceptionHandler(Clock clock) {
        this.clock = clock;
    }

    /**
     * Errores de negocio y de validación del dominio y la aplicación.
     *
     * @param exception error con su código del contrato
     * @param request petición en curso
     * @return la respuesta con el código HTTP que corresponde al código del error
     */
    @ExceptionHandler(DomainException.class)
    public ResponseEntity<ApiErrorResponse> handleDomain(DomainException exception, HttpServletRequest request) {
        HttpStatus status = STATUS_BY_CODE.getOrDefault(exception.code(), HttpStatus.INTERNAL_SERVER_ERROR);
        List<FieldErrorResponse> errors = null;
        if (exception instanceof ValidationException validation) {
            errors = validation.errors().stream()
                    .map(error -> new FieldErrorResponse(error.field(), error.code())).toList();
        }
        return build(status, exception.code(), exception.getMessage(), request, errors);
    }

    /**
     * Id de ruta que no es un UUID: se trata como un vehículo inexistente.
     *
     * @param exception error de la capa REST
     * @param request petición en curso
     * @return 404 {@code VEHICLE_NOT_FOUND}
     */
    @ExceptionHandler(InvalidVehicleIdException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidVehicleId(InvalidVehicleIdException exception,
            HttpServletRequest request) {
        return build(HttpStatus.NOT_FOUND, "VEHICLE_NOT_FOUND", exception.getMessage(), request, null);
    }

    /**
     * Cuerpo ilegible: JSON mal formado, tipo incorrecto o valor de enum desconocido.
     *
     * @param exception error de Jackson envuelto por Spring
     * @param request petición en curso
     * @return 400 {@code VALIDATION_ERROR}, con el campo si se pudo identificar
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadable(HttpMessageNotReadableException exception,
            HttpServletRequest request) {
        List<FieldErrorResponse> errors = List.of();
        if (exception.getCause() instanceof JsonMappingException mapping && !mapping.getPath().isEmpty()) {
            errors = List.of(new FieldErrorResponse(toSnakeCase(mapping.getPath().get(0).getFieldName()),
                    "INVALID_FORMAT"));
        }
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "The request body is not valid", request, errors);
    }

    /**
     * Parámetro de consulta o de ruta con un tipo incorrecto.
     *
     * @param exception error de conversión
     * @param request petición en curso
     * @return 400 {@code VALIDATION_ERROR} con el parámetro como campo
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException exception,
            HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "The request has invalid fields", request,
                List.of(new FieldErrorResponse(toSnakeCase(exception.getName()), "INVALID_FORMAT")));
    }

    /**
     * Base de datos caída o sin conexión: se registra con nivel ERROR y se responde 503 para que el
     * cliente sepa que puede reintentar. Las violaciones de restricciones no entran aquí.
     *
     * @param exception falla de acceso a la base de datos
     * @param request petición en curso
     * @return 503 {@code SERVICE_UNAVAILABLE}, sin detalles internos
     */
    @ExceptionHandler({DataAccessResourceFailureException.class, TransientDataAccessException.class,
        RecoverableDataAccessException.class, CannotCreateTransactionException.class})
    public ResponseEntity<ApiErrorResponse> handleDatabaseUnavailable(Exception exception,
            HttpServletRequest request) {
        LOG.error("Database unavailable on {}", request.getRequestURI().replaceAll("[\r\n]", "_"), exception);
        return build(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE",
                "Service temporarily unavailable, please try again", request, null);
    }

    /**
     * Otra petición modificó el mismo vehículo y el reintento del caso de uso también chocó: se registra
     * con nivel WARN, porque es un conflicto esperable y no una falla, y se responde 503 para que el
     * cliente reintente.
     *
     * @param exception conflicto detectado al guardar
     * @param request petición en curso
     * @return 503 {@code SERVICE_UNAVAILABLE}, sin detalles internos
     */
    @ExceptionHandler(ConcurrentVehicleUpdateException.class)
    public ResponseEntity<ApiErrorResponse> handleConcurrentUpdate(ConcurrentVehicleUpdateException exception,
            HttpServletRequest request) {
        LOG.warn("Concurrent update conflict on {}", request.getRequestURI().replaceAll("[\r\n]", "_"));
        return build(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE",
                "Service temporarily unavailable, please try again", request, null);
    }

    /**
     * Ruta que no existe (por ejemplo {@code /robots.txt} o {@code /}). Antes caía en el manejador
     * genérico y respondía 500 con un stack trace en el log por cada petición (hallazgo de ZAP).
     *
     * @param exception ruta sin controlador ni recurso estático
     * @param request petición en curso
     * @return 404 {@code NOT_FOUND}, sin detalles internos
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNoResource(NoResourceFoundException exception,
            HttpServletRequest request) {
        LOG.debug("No resource for {}", request.getRequestURI().replaceAll("[\r\n]", "_"));
        return build(HttpStatus.NOT_FOUND, "NOT_FOUND", "Resource not found", request, null);
    }

    /**
     * Método HTTP que la ruta no admite (por ejemplo {@code PATCH /vehicles}).
     *
     * @param exception método no soportado, con los métodos permitidos
     * @param request petición en curso
     * @return 405 {@code METHOD_NOT_ALLOWED} con la cabecera {@code Allow}
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodNotAllowed(HttpRequestMethodNotSupportedException exception,
            HttpServletRequest request) {
        ApiErrorResponse body = new ApiErrorResponse("METHOD_NOT_ALLOWED", "Method not allowed",
                OffsetDateTime.now(clock), request.getRequestURI(), null);
        Set<HttpMethod> allowed = exception.getSupportedHttpMethods();
        ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED);
        if (allowed != null) {
            response.allow(allowed.toArray(HttpMethod[]::new));
        }
        return response.body(body);
    }

    /**
     * Cuerpo con un {@code Content-Type} que la ruta no acepta (por ejemplo {@code text/plain}).
     *
     * @param exception tipo de contenido no soportado
     * @param request petición en curso
     * @return 415 {@code UNSUPPORTED_MEDIA_TYPE}
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleUnsupportedMediaType(HttpMediaTypeNotSupportedException exception,
            HttpServletRequest request) {
        return build(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "Content type not supported",
                request, null);
    }

    /**
     * El cliente pide un formato que no se puede producir. Se responde sin cuerpo, porque el JSON
     * de error tampoco sería aceptable para ese cliente.
     *
     * @param exception formato de respuesta no aceptable
     * @return 406 sin cuerpo
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<Void> handleNotAcceptable(HttpMediaTypeNotAcceptableException exception) {
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).build();
    }

    /**
     * Cualquier otra falla: se registra y se responde sin detalles internos.
     *
     * @param exception error inesperado
     * @param request petición en curso
     * @return 500 {@code INTERNAL_ERROR}
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception exception, HttpServletRequest request) {
        LOG.error("Unexpected error on {}", request.getRequestURI().replaceAll("[\r\n]", "_"), exception);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Unexpected error", request, null);
    }

    private ResponseEntity<ApiErrorResponse> build(HttpStatus status, String code, String message,
            HttpServletRequest request, List<FieldErrorResponse> errors) {
        ApiErrorResponse body = new ApiErrorResponse(code, message, OffsetDateTime.now(clock),
                request.getRequestURI(), errors);
        return ResponseEntity.status(status).body(body);
    }

    private static String toSnakeCase(String name) {
        return name.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }
}