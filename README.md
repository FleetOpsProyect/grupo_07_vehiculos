# MS Vehículos — FleetOps (Grupo 7)

Microservicio de **Vehículos** de la plataforma FleetOps (FleetCorp S.A.), curso Desarrollo de Software III.
Es la fuente de verdad del parque automotor: registra los vehículos, calcula su estado a partir de bloqueos
(mantenimiento, incidentes, documentos y rutas), lleva el odómetro oficial y el historial de cambios de estado,
y se comunica con los demás microservicios por HTTP y por eventos (SNS/SQS).

| | |
| --- | --- |
| **Swagger (producción)** | https://fleetops-vehiculos.duckdns.org/swagger-ui/index.html |
| **OpenAPI (JSON)** | https://fleetops-vehiculos.duckdns.org/v3/api-docs |
| **URL base para otros microservicios** | `https://fleetops-vehiculos.duckdns.org` (sin token) |
| **URL para el frontend y usuarios** | API Gateway del curso: `https://pszxfbn1l0.execute-api.us-east-1.amazonaws.com` (con token de Cognito) |
| **Estado del servicio** | https://fleetops-vehiculos.duckdns.org/ready |
| **Topic de eventos** | `arn:aws:sns:us-east-2:315046343328:fleetops_vehicle_events` |

## Qué hace en FleetOps

Participación de Vehículos en los procesos del documento de procesos del curso:

| Proceso | Papel de Vehículos | Cómo |
| --- | --- | --- |
| **1. Solicitud y asignación** | Entrega a Asignaciones los vehículos ACTIVE de un tipo con documentos vigentes hasta una fecha | `GET /vehicles?valid_until=…`, que consulta a Documentación |
| **2B. Incidente grave** | Bloquea el vehículo (BLOCKED) | Consume `severe_incident_reported_event` |
| **3A. Renovación documental** | Reactiva el vehículo | Consume `document_renewed_event` |
| **3B. Vencimiento documental** | Pasa el vehículo a INACTIVE_EXPIRED_DOCUMENTS | Consume `document_expired_event` |
| **4. Mantenimiento preventivo** | Entrega la flota activa con odómetro, pasa el vehículo a IN_MAINTENANCE y lo libera al terminar | `GET /vehicles?status=ACTIVE`, `PUT /vehicles/{id}/status` y consume `maintenance_completed_event` |
| **5. Telemetría y rutas** | Entrega el odómetro oficial, marca el vehículo en ruta y suma la distancia al terminar | `GET /vehicles/{id}` y consume `route_started_event` / `route_completed_event` |
| **6A. CRUD de vehículos** | Alta, edición y baja lógica (consultando antes a Asignaciones) | `POST`, `PUT` y `DELETE /vehicles…` |
| **8. Reportes** | Entrega el estado de la flota | `GET /vehicles` con el bloque `summary` |

Además publica eventos para que los demás reaccionen: alta, edición, cambio de estado, baja y actualización
del odómetro.

## Tecnologías

| Área | Herramienta |
| --- | --- |
| Lenguaje y framework | Java 21, Spring Boot 3.5.14, Gradle |
| Persistencia | PostgreSQL 17.5, Spring Data JPA, Flyway (migraciones V1–V7 y carga inicial) |
| API | Spring Web, springdoc-openapi (Swagger) |
| Resiliencia | Resilience4j (circuit breaker hacia Documentación) |
| Mensajería | AWS SDK v2: SNS (publicar) y SQS (consumir); LocalStack en local |
| Observabilidad | Spring Boot Actuator, Micrometer y Prometheus |
| Pruebas | JUnit 5, Mockito, AssertJ, Testcontainers, ArchUnit, MockMvc |
| Calidad | Checkstyle, JaCoCo, SonarCloud |
| Contenedores y despliegue | Docker, Docker Compose, Docker Hub, GitHub Actions, AWS EC2 |
| Borde | Nginx (proxy inverso), Let's Encrypt (Certbot), DuckDNS, AWS API Gateway + Cognito |

## Modelo del vehículo

### Campos

| Campo | Tipo | Regla |
| --- | --- | --- |
| `vehicle_id` | UUID | Lo genera el servicio |
| `plate` | Texto | 3 letras y 3 números (`ABC123`). Se normaliza a mayúsculas y sin espacios ni guiones. Única entre los vehículos no eliminados. No editable |
| `vehicle_type` | Enum | `CAR`, `PICKUP_TRUCK` o `SPECIALIZED_VEHICLE`. No editable |
| `brand` | Texto | Obligatorio, 2 a 50 caracteres |
| `model` | Texto | Obligatorio, 1 a 50 caracteres |
| `year` | Entero | Obligatorio, de 1980 hasta el año actual + 1 |
| `color` | Texto | Opcional, máximo 30 caracteres |
| `notes` | Texto | Opcional, máximo 500 caracteres |
| `odometer_km` | Decimal | Obligatorio en el alta, de 0 a 2 000 000, un decimal. Después solo lo cambia el fin de ruta. No editable por `PUT` |
| `status` | Enum | **Calculado**, nunca se asigna a mano (ver abajo) |
| `active_blocks` | Lista | Bloqueos vigentes (`block_key`, `type`, `source_id`, `reason`, `created_at`) |
| `active_route_id` | UUID | Ruta en curso, o `null` |
| `deleted` | Booleano | Baja lógica |
| `created_at`, `updated_at` | Fecha | ISO 8601 en GMT-5 |

### Estado calculado

El estado sale de los bloqueos y de la ruta activa, con esta prioridad (`VehicleStatusRule`):

| Prioridad | Estado | Cuándo |
| --- | --- | --- |
| 1 | `DELETED` | Baja lógica |
| 2 | `BLOCKED` | Algún bloqueo `INCIDENT:<incident_id>` |
| 3 | `IN_MAINTENANCE` | Algún bloqueo `MAINTENANCE:<maintenance_id>` |
| 4 | `INACTIVE_EXPIRED_DOCUMENTS` | Algún bloqueo `DOCUMENT:<document_id>` |
| 5 | `ON_ROUTE` | Ruta en curso y sin bloqueos |
| 6 | `ACTIVE` | Ninguno de los anteriores |

Un vehículo puede tener varios bloqueos a la vez (por ejemplo, SOAT y tecnomecánica vencidos): vuelve a
`ACTIVE` solo cuando se quitan todos. Solo `ACTIVE` es asignable (`is_assignable` en los eventos).

### Versiones

| Campo | Para qué |
| --- | --- |
| `version` | Bloqueo optimista de JPA (interno; no sale en la API) |
| `version_number` | Versión de negocio que viaja en los eventos: 0 en el alta y +1 con cada cambio real. Los suscriptores descartan eventos con un `version_number` menor o igual al último que procesaron |

### Historial de estados

Cada cambio de estado deja una fila en `status_history` con estado anterior, estado nuevo, causa, id del
origen y fecha. Causas: `VEHICLE_CREATED`, `MAINTENANCE_STARTED`, `MAINTENANCE_COMPLETED`, `INCIDENT_REPORTED`,
`DOCUMENT_EXPIRED`, `DOCUMENT_RENEWED`, `ROUTE_STARTED`, `ROUTE_FINISHED` y `VEHICLE_DELETED`. Se consulta con
`GET /vehicles/{id}/history`.

## Endpoints

Todas las respuestas son JSON en `snake_case`, con fechas en GMT-5. Los ids de ruta que no son UUID canónico
responden 404. Cada respuesta lleva `X-Correlation-Id` (se reenvía el que llegue, o se genera uno).

| Método y ruta | Qué hace | Roles por el API Gateway | Respuestas |
| --- | --- | --- | --- |
| `POST /vehicles` | Registra un vehículo en ACTIVE | FLEET_ADMIN | 201, 400, 409 `PLATE_ALREADY_EXISTS`, 503 |
| `GET /vehicles` | Lista paginada con filtros y conteo por estado | FLEET_ADMIN, MANAGEMENT | 200, 400, 503 |
| `GET /vehicles?valid_until=AAAA-MM-DD` | Vehículos ACTIVE con documentos vigentes hasta la fecha (consulta a Documentación) | FLEET_ADMIN, MANAGEMENT | 200, 400, 503 `DOCUMENT_SERVICE_UNAVAILABLE` |
| `GET /vehicles/{id}` | Detalle completo (incluye eliminados) | FLEET_ADMIN, MAINTENANCE_TECHNICIAN, EMPLOYEE | 200, 404, 503 |
| `PUT /vehicles/{id}` | Edita marca, modelo, año, color y notas | FLEET_ADMIN | 200, 400, 404, 503 |
| `DELETE /vehicles/{id}` | Baja lógica, si no tiene asignaciones activas (consulta a Asignaciones) | FLEET_ADMIN | 200, 404, 409 `VEHICLE_HAS_ACTIVE_ASSIGNMENTS`, 503 |
| `GET /vehicles/{id}/history` | Historial de estados, paginado | FLEET_ADMIN | 200, 400, 404, 503 |
| `PUT /vehicles/{id}/status` | Pasa a IN_MAINTENANCE (lo usa Mantenimiento) | **Interno**: no está en el gateway | 200, 400, 404, 409, 422, 503 |
| `GET /ready` | Disponibilidad (base de datos incluida) | Público | 200 `UP` / 503 `DOWN` |

Por el API Gateway, el autorizador responde **401** `{"message":"Unauthorized"}` (sin token o token inválido)
y **403** `{"message":"Forbidden"}` (token vencido o rol no permitido). Esas respuestas no las da este servicio.

### POST /vehicles

```json
{
  "plate": "ABC123",
  "vehicle_type": "PICKUP_TRUCK",
  "brand": "Toyota",
  "model": "Hilux",
  "year": 2023,
  "color": "White",
  "notes": "Assigned to Cali branch",
  "odometer_km": 15200.5
}
```

Responde 201 con el vehículo completo y la cabecera `Location: /vehicles/{id}`. Publica `vehicle_created_event`.

### GET /vehicles

| Parámetro | Valor | Por defecto |
| --- | --- | --- |
| `status` | `ACTIVE`, `ON_ROUTE`, `BLOCKED`, `IN_MAINTENANCE` o `INACTIVE_EXPIRED_DOCUMENTS` (`DELETED` responde 400) | Sin filtro |
| `type` | `CAR`, `PICKUP_TRUCK` o `SPECIALIZED_VEHICLE` | Sin filtro |
| `page` | Desde 0 | 0 |
| `size` | 1 a 100 | 20 |

```json
{
  "content": [
    { "vehicle_id": "…", "plate": "ABC123", "vehicle_type": "CAR", "brand": "Kia", "model": "Picanto",
      "year": 2022, "odometer_km": 500.0, "status": "ACTIVE" }
  ],
  "page": 0, "size": 20, "total": 1,
  "summary": { "ACTIVE": 1, "ON_ROUTE": 0, "BLOCKED": 0, "IN_MAINTENANCE": 0, "INACTIVE_EXPIRED_DOCUMENTS": 0 }
}
```

`summary` cuenta toda la flota (sin eliminados), sin importar los filtros. Los eliminados no aparecen en el
listado.

### GET /vehicles?valid_until=AAAA-MM-DD

Para el proceso 1 (Asignaciones). Con `valid_until`, `status`, `page` y `size` se ignoran; `type` sí se aplica.

1. Toma los vehículos ACTIVE (del tipo pedido, si viene).
2. Pregunta a Documentación, en lotes de 100, cuáles tienen todos sus documentos obligatorios vigentes hasta
   esa fecha (SOAT, revisión tecnomecánica y tarjeta de propiedad).
3. Devuelve hasta 500, sin paginar:

```json
{ "content": [ { "vehicle_id": "…", "plate": "FED275", "…": "…" } ], "total": 2, "truncated": false }
```

| Caso | Respuesta |
| --- | --- |
| Fecha con formato inválido | 400 `INVALID_FORMAT` |
| Fecha anterior a hoy (GMT-5) | 400 `OUT_OF_RANGE` |
| Documentación falla, tarda más de 2 s o el circuito está abierto | 503 `DOCUMENT_SERVICE_UNAVAILABLE` (nunca una lista sin validar) |
| Más de 500 aptos | `content` con 500, `total` con el número real y `truncated: true` |

### GET /vehicles/{id}

Detalle completo, incluido un vehículo eliminado (con `deleted: true`). Ejemplo:

```json
{
  "vehicle_id": "3451d013-5675-46ad-b25b-55dd78572976", "plate": "VZZ960", "vehicle_type": "CAR",
  "brand": "Chevrolet", "model": "Onix", "year": 2020, "color": "Silver", "notes": "…",
  "odometer_km": 96395.4, "status": "IN_MAINTENANCE",
  "active_blocks": [
    { "block_key": "MAINTENANCE:1261…", "type": "MAINTENANCE", "source_id": "1261…", "reason": "PREVENTIVE",
      "created_at": "2026-12-08T02:00:01-05:00" }
  ],
  "active_route_id": null, "deleted": false,
  "created_at": "2026-01-05T08:00:00-05:00", "updated_at": "2026-12-08T02:00:01-05:00"
}
```

### PUT /vehicles/{id}

Reemplaza los campos editables: `brand`, `model` y `year` son obligatorios; `color` y `notes`, opcionales.
Si llegan `plate`, `vehicle_type`, `odometer_km` o `status`, responde 400 `NOT_EDITABLE`. Un vehículo eliminado
responde 404. Si algún campo cambia, sube `version_number` y publica `vehicle_updated_event` con
`changed_fields`; si no cambia nada, no publica.

### PUT /vehicles/{id}/status (interno, para Mantenimiento)

```json
{ "status": "IN_MAINTENANCE", "maintenance_id": "c56a4180-65aa-42ec-a945-5fd21dec0538" }
```

| Caso | Respuesta |
| --- | --- |
| Vehículo ACTIVE | 200, queda IN_MAINTENANCE con el bloqueo `MAINTENANCE:<maintenance_id>` |
| Mismo `maintenance_id` otra vez | 200 sin cambios (idempotente) |
| Falta `status` o `maintenance_id`, o no es UUID | 400 `VALIDATION_ERROR` |
| No existe o está eliminado | 404 |
| No estaba ACTIVE | 409 `INVALID_STATUS_TRANSITION` |
| `status` distinto de IN_MAINTENANCE | 422 `STATUS_NOT_ALLOWED` |

Para salir de mantenimiento no hay endpoint: Mantenimiento publica `maintenance_completed_event` con el mismo
`maintenance_id`.

### DELETE /vehicles/{id}

1. Consulta a Asignaciones `GET /assignment/active?vehicle_id={id}` (fuera de la transacción).
2. Si `total` es mayor que 0 → 409 `VEHICLE_HAS_ACTIVE_ASSIGNMENTS`.
3. Si es 0 → baja lógica (`deleted = true`, estado `DELETED`), fila `VEHICLE_DELETED` en el historial y
   `vehicle_deleted_event`. Responde:

```json
{ "vehicle_id": "…", "plate": "DEL001", "status": "DELETED", "deleted": true, "updated_at": "…" }
```

Repetir la baja de un vehículo ya eliminado responde 200 sin publicar de nuevo. Si Asignaciones no responde en
2 s, responde un código distinto de 2xx o no trae `total`, responde 503 `ASSIGNMENT_SERVICE_UNAVAILABLE` y **no
borra**. Nunca se borra físicamente.

### GET /vehicles/{id}/history

Parámetros `page` (desde 0, por defecto 0) y `size` (1 a 100, por defecto 20). Incluye vehículos eliminados,
porque el historial sirve para auditoría.

```json
{
  "vehicle_id": "…", "plate": "HIS001",
  "content": [
    { "changed_at": "2026-12-08T18:51:00-05:00", "from_status": "ACTIVE", "to_status": "IN_MAINTENANCE",
      "cause": "MAINTENANCE_STARTED", "source_id": "c56a4180-…" },
    { "changed_at": "2026-12-08T18:50:37-05:00", "from_status": null, "to_status": "ACTIVE",
      "cause": "VEHICLE_CREATED", "source_id": null }
  ],
  "page": 0, "size": 20, "total": 2
}
```

Del cambio más reciente al más antiguo. 400 si `page` o `size` son inválidos; 404 si el vehículo no existe o
el id no es UUID. Solo lee la base propia: no llama a otros servicios.

## Formato de errores

```json
{
  "code": "VALIDATION_ERROR",
  "message": "The request has invalid fields",
  "timestamp": "2026-12-08T18:51:13-05:00",
  "path": "/vehicles/…/history",
  "errors": [ { "field": "page", "code": "OUT_OF_RANGE" } ]
}
```

| `code` | HTTP | Cuándo |
| --- | --- | --- |
| `VALIDATION_ERROR` | 400 | Campos o parámetros inválidos. `errors[].code`: `REQUIRED`, `INVALID_FORMAT`, `OUT_OF_RANGE`, `TOO_LONG` o `NOT_EDITABLE`. Se reportan todos a la vez |
| `VEHICLE_NOT_FOUND` | 404 | No existe, está eliminado (en edición) o el id no es UUID |
| `PLATE_ALREADY_EXISTS` | 409 | Placa repetida |
| `INVALID_STATUS_TRANSITION` | 409 | Paso a mantenimiento desde un estado distinto de ACTIVE |
| `VEHICLE_HAS_ACTIVE_ASSIGNMENTS` | 409 | Baja de un vehículo con asignaciones PENDIENTE o EN_CURSO |
| `STATUS_NOT_ALLOWED` | 422 | Estado pedido distinto de IN_MAINTENANCE |
| `DOCUMENT_SERVICE_UNAVAILABLE` | 503 | Documentación no responde |
| `ASSIGNMENT_SERVICE_UNAVAILABLE` | 503 | Asignaciones no responde |
| `SERVICE_UNAVAILABLE` | 503 | La base de datos no responde (o conflicto de concurrencia que no se pudo reintentar) |
| `INTERNAL_ERROR` | 500 | Error no previsto (también una ruta que no existe) |

## Integraciones síncronas (HTTP)

### Servicios que consume Vehículos

| Servicio | Endpoint | Lo usa | URL configurada | Autenticación | Resiliencia |
| --- | --- | --- | --- | --- | --- |
| **Documentación (G1)** | `GET /documents/validity-check?owner_type=VEHICLE&valid_until=…&owner_ids=…&page=0&size=100` | `GET /vehicles?valid_until` | `https://pszxfbn1l0.execute-api.us-east-1.amazonaws.com` (por el API Gateway; esa ruta va sin token y el gateway agrega el secreto que exige el Caddy de G1) | Ninguna | Timeout 2 s y circuit breaker (5 fallos seguidos lo abren 30 s; luego deja pasar una llamada de prueba) |
| **Asignaciones (G2)** | `GET /assignment/active?vehicle_id={id}` | `DELETE /vehicles/{id}` | `https://ms-asignaciones.duckdns.org` (directo al Nginx de G2) | Ninguna | Timeout 2 s; cualquier falla → 503 y no se borra |

De la respuesta de Documentación solo se lee `data[].owner_id`; de la de Asignaciones, solo `total`. Las dos
llamadas reenvían el `X-Correlation-Id`. Ambas URL viven en el `.env` del EC2 (`DOCUMENTS_SERVICE_URL` y
`ASSIGNMENTS_SERVICE_URL`), no en el repositorio.

Verificadas en producción el 8 de diciembre de 2026: `GET /vehicles?valid_until=2026-12-31` respondió 200 con
los vehículos aptos según Documentación, y `DELETE` de un vehículo de prueba respondió 200 tras consultar a
Asignaciones (`total: 0`).

### Servicios que consumen a Vehículos

| Servicio | Endpoint | Para qué |
| --- | --- | --- |
| Asignaciones (G2) | `GET /vehicles?type=…&valid_until=…` | Candidatos para una asignación (proceso 1) |
| Mantenimiento (G3) | `GET /vehicles?status=ACTIVE` y `PUT /vehicles/{id}/status` | Odómetros para su scheduler y paso a mantenimiento (proceso 4) |
| Telemetría y Rutas (G6) | `GET /vehicles/{id}` | Odómetro oficial al iniciar una ruta (proceso 5) |
| Reportes (G10) | `GET /vehicles` | Disponibilidad de la flota con `summary` (proceso 8) |
| Frontend | Todas las públicas, por el API Gateway | Usuarios con token de Cognito |

Los microservicios llaman directo a `https://fleetops-vehiculos.duckdns.org`, sin token. Con `valid_until` la
respuesta trae todos los aptos de una vez: no hay que pedir la página siguiente.

## Mensajería (SNS y SQS)

### Eventos que publica Vehículos

Topic `fleetops_vehicle_events` (us-east-2). Cada mensaje lleva el atributo `event_type` para que los
suscriptores filtren.

| Evento | Lo registra | Cuándo | `data` |
| --- | --- | --- | --- |
| `vehicle_created_event` | `RegisterVehicleService` | `POST /vehicles` exitoso | `vehicle_id`, `plate`, `vehicle_type`, `brand`, `model`, `year`, `color`, `notes`, `odometer_km`, `status`, `version_number` (0) |
| `vehicle_updated_event` | `UpdateVehicleService` | `PUT` que cambia algún campo | `vehicle_id`, `changed_fields`, `plate`, `vehicle_type`, `brand`, `model`, `year`, `color`, `notes`, `version_number` |
| `vehicle_status_changed_event` | `ChangeToMaintenanceService` y los consumidores | Cambian los bloqueos o la ruta cambia el estado | `vehicle_id`, `previous_status`, `status`, `cause {type, action, source_id}`, `active_blocks`, `is_assignable`, `version_number` |
| `vehicle_deleted_event` | `DeleteVehicleService` | `DELETE` exitoso (la primera vez) | `vehicle_id`, `plate`, `deleted_at`, `version_number` |
| `vehicle_odometer_updated_event` | `RouteFinishedHandler` | Fin de ruta aplicado | `vehicle_id`, `route_id`, `previous_odometer_km`, `distance_km`, `odometer_km`, `version_number` |

`cause.type`: `MAINTENANCE`, `INCIDENT`, `DOCUMENT` o `ROUTE`; `cause.action`: `BLOCK_ADDED`, `BLOCK_REMOVED`,
`ROUTE_STARTED` o `ROUTE_FINISHED`.

Sobre común (contrato del curso):

```json
{
  "event_id": "uuid",
  "event_type": "vehicle_status_changed_event",
  "occurred_at": "2026-12-08T14:40:00-05:00",
  "source": "vehicle",
  "correlation_id": "uuid",
  "data": { }
}
```

### Suscriptores del topic

| Grupo | Cuenta | Cola | Qué usa |
| --- | --- | --- | --- |
| Asignaciones (G2) | 292759602254 | `assignments_vehicle_queue` | `vehicle_status_changed_event` |
| Documentación (G1) | 651147260933 | `fleetops_document_vehicle_events_queue` | `vehicle_created_event` y `vehicle_deleted_event` (réplica de vehículos) |

La política del topic da permiso de suscripción por cuenta (Sids `PermitirAsignaciones`,
`PermitirMantenimiento`, `PermitirDocumentacionG1`, `PermitirNotificaciones`). Según el documento de procesos,
Notificaciones (G4) no consume eventos de Vehículos: su suscripción y su permiso se retiran.

### Eventos que consume Vehículos

Cola `vehicles_queue` (con DLQ `vehicles_queue_dlq` al tercer intento). El lector acepta mensajes con o sin
*raw message delivery*.

| Evento | Grupo | Consumidor | Efecto |
| --- | --- | --- | --- |
| `severe_incident_reported_event` | G5 Incidentes | `SevereIncidentReportedHandler` | Agrega `INCIDENT:<incident_id>` → BLOCKED |
| `maintenance_completed_event` | G3 Mantenimiento | `MaintenanceCompletedHandler` | Quita `MAINTENANCE:<maintenance_id>` (acepta `maintenance_order_id`, UUID) y, si viene, `INCIDENT:<incident_id>` |
| `document_expired_event` | G1 Documentación | `DocumentExpiredHandler` | Si `owner_type` es VEHICLE, agrega `DOCUMENT:<document_id>` → INACTIVE_EXPIRED_DOCUMENTS |
| `document_renewed_event` | G1 Documentación | `DocumentRenewedHandler` | Si `owner_type` es VEHICLE, quita `DOCUMENT:<previous_document_id>` |
| `route_started_event` | G6 Telemetría y Rutas | `RouteStartedHandler` | Marca la ruta en curso → ON_ROUTE si no hay bloqueos |
| `route_completed_event` | G6 Telemetría y Rutas | `RouteFinishedHandler` | Suma `distance_km` una sola vez por `route_id` (tabla `applied_route`) y libera la ruta |

Suscripción de `vehicles_queue` al topic `fleetops_document_events` de G1: **activa**, sin filtro, confirmada
el 6 de diciembre de 2026. Los mensajes de G1 llegan y se leen (un `document_registered_event` se descarta,
porque un documento vigente no cambia el vehículo).

Reglas comunes del consumo:

- Un `event_id` ya procesado (`processed_events`) se descarta: entrega al menos una vez, sin duplicar efectos.
- Un `event_type` sin consumidor se registra en el log y se borra.
- Un vehículo desconocido o eliminado no cambia (salvo el fin de ruta, que suma igual) y queda en el log como
  `had no effect`.
- Repetir un bloqueo o quitar uno que no existe no hace nada. Solo se publica `vehicle_status_changed_event`
  si el estado realmente cambia (en los consumidores de documentos).
- Un campo obligatorio ausente o inválido lanza `InvalidEventDataException`; el mensaje se reintenta y al
  tercer fallo pasa a la DLQ.

### Outbox transaccional

```
caso de uso ──(misma transacción)──▶ outbox_events (PENDING)
                                          │ cada 2 s: hasta 50, del más antiguo, FOR UPDATE SKIP LOCKED
                                          ▼
                                 OutboxPublisherJob ──▶ SNS fleetops_vehicle_events (atributo event_type)
                                                        └─ si falla: attempts+1, last_error, sigue PENDING

SQS vehicles_queue ──▶ SqsQueueListener (long polling 20 s, hasta 10) ──▶ ProcessIncomingEventService
        │                  (una transacción: processed_events + IncomingEventHandler + EventOutbox)
        └─ error: no se borra; al 3.er fallo pasa a vehicles_queue_dlq
```

- Si la transacción del caso de uso se revierte, el evento no queda. Si SNS cae, la API sigue respondiendo y
  los eventos esperan en el outbox.
- Consultar la base cada 2 s no tiene costo (PostgreSQL propio); solo se llama a SNS cuando hay eventos.
- El lector de SQS hace como máximo unas 3 peticiones por minuto (long polling), dentro de la capa gratuita.

**Métricas** (en `/metrics`, puerto 18001): `vehicles_outbox_pending`, `vehicles_outbox_published_total`,
`vehicles_messages_consumed_total` y `vehicles_messaging_errors_total{operation="publish|consume"}`.

## Seguridad

| Capa | Cómo |
| --- | --- |
| **Usuarios (frontend)** | Entran por el **API Gateway** del curso (`fleetops-api`). El autorizador Lambda `fleetops-authorizer` valida el ID token de **Cognito** y el rol según su catálogo de rutas (ver la columna de roles en [Endpoints](#endpoints)). Las 6 rutas públicas de Vehículos tienen el autorizador asociado |
| **Cifrado** | Todo el tráfico externo va por HTTPS: Nginx en el EC2 con certificado de Let's Encrypt (Certbot, renovación automática con `certbot-renew.timer`) |
| **Proxy inverso** | Nginx recibe en 443 y reenvía a la app en `127.0.0.1:8085` con `Host`, `X-Real-IP`, `X-Forwarded-For` y `X-Forwarded-Proto`. La app usa esos encabezados (`server.forward-headers-strategy: framework`), y por eso Swagger arma sus URL con `https://` |
| **Entre microservicios** | Llamadas directas a la URL de DuckDNS, sin token (un backend no tiene usuario de Cognito). Por eso el servicio no valida el JWT dentro del código: si lo hiciera, Asignaciones, Mantenimiento, Telemetría y Reportes no podrían llamarlo |
| **Llave X-Api-Key** | Eliminada. Ya no se usa en el código ni en las integraciones del gateway |
| **Secretos** | Nunca en el repositorio: contraseñas de base de datos y URL de otros servicios solo en el `.env` del EC2; credenciales de AWS por el rol de la instancia; claves de Docker Hub, SSH y Sonar como *secrets* de GitHub |
| **Trazabilidad** | `X-Correlation-Id` en cada petición, en los logs y en los eventos |
| **Integridad de datos** | Placa única con índice parcial, bloqueo optimista, idempotencia de eventos, baja solo lógica |

Los hallazgos de OWASP ZAP y Strix del informe de seguridad se corrigen en la rama `fix/zap-hallazgos`
(cabeceras de seguridad, respuestas 404/405/415 correctas y `/health` público); esa rama aún no está fusionada.

## Infraestructura en producción

```
Usuario/Frontend ──HTTPS──▶ API Gateway (us-east-1) ──Cognito + Lambda authorizer──┐
                                                                                     ▼
Otros microservicios ─────────────HTTPS───────────▶ fleetops-vehiculos.duckdns.org (Nginx :443)
                                                                                     │
                                                           127.0.0.1:8085 ◀──────────┘
                                                       vehiculos_api_prod (Spring Boot)
                                                                 │
                                                       vehiculos_postgres_prod (PostgreSQL 17.5)
```

| Elemento | Valor |
| --- | --- |
| Instancia | EC2 `i-0fefab71bfedb67ec`, t3.micro, Amazon Linux 2023, us-east-2 (Ohio) |
| IP pública | Elastic IP `3.128.89.205` (no cambia aunque se detenga la instancia) |
| Dominio | `fleetops-vehiculos.duckdns.org` → `3.128.89.205` |
| Proxy | Nginx, `/etc/nginx/conf.d/microservicio.conf`, redirección HTTP → HTTPS |
| Contenedores | `vehiculos_api_prod` (imagen `sxthy/ms-vehiculos:<sha>`) y `vehiculos_postgres_prod`, con `restart: unless-stopped` (arrancan solos con la instancia) |
| Carpeta | `~/app` (`docker-compose.prod.yml`, `deploy.sh`, `.env`, `.deployed_tag`) |
| Mensajería | Topic `fleetops_vehicle_events`, colas `vehicles_queue` y `vehicles_queue_dlq` (us-east-2) |

| Puerto | Para qué | Expuesto |
| --- | --- | --- |
| 443 / 80 | Nginx (HTTPS; el 80 redirige) | Sí |
| 8085 | API (detrás de Nginx) | Hoy sí; se cerrará cuando todos usen la URL de DuckDNS |
| 18001 | Actuator: `/health` y `/metrics` (Prometheus) | Sí, para Prometheus |
| 19100 / 18080 | Node Exporter y cAdvisor (Prometheus) | Sí, para Prometheus |
| 22 | SSH | Sí |

Prometheus (`monitoring/prometheus.yml`) lee `3.128.89.205:19100` (máquina), `:18080` (contenedores) y
`:18001` (API), cada 15 s.

## Base de datos

| Migración | Tabla o cambio |
| --- | --- |
| V1 | `vehicle` (placa única entre no eliminados: `ux_vehicle_plate_active`; índice por estado y tipo) |
| V2 | `vehicle_block` (bloqueos; único por vehículo y `block_key`) |
| V3 | `status_history` (índice por vehículo y fecha) |
| V4 | `outbox_events` (PENDING / PUBLISHED, intentos y último error) y `processed_events` (idempotencia) |
| V5 | `vehicle.version_number` |
| V6 | `applied_route` (rutas ya sumadas al odómetro) |
| V7 | `status_history.incident_id` |
| R (repetible) | Carga inicial de 250 vehículos (100 CAR, 100 PICKUP_TRUCK, 50 SPECIALIZED_VEHICLE), con su fila `VEHICLE_CREATED`. Solo corre si cambia el archivo; nunca duplica ni pisa datos |

Las pruebas no usan la carga inicial: cada prueba crea sus datos.

## Configuración (variables de entorno)

| Variable | Para qué | Por defecto |
| --- | --- | --- |
| `DB_NAME`, `DB_USER`, `DB_PASS` | Base de datos | `DB_PASS` es obligatoria |
| `SPRING_PROFILES_ACTIVE` | Perfil (`test` en el EC2) | `dev` |
| `DOCUMENTS_SERVICE_URL` | URL de Documentación | `http://localhost:8081` |
| `DOCUMENTS_TIMEOUT_MS` | Tiempo máximo con Documentación | 2000 |
| `DOCUMENTS_CB_FAILURES` / `DOCUMENTS_CB_WAIT_MS` | Circuit breaker | 5 / 30000 |
| `ASSIGNMENTS_SERVICE_URL` | URL de Asignaciones | `http://localhost:8082` |
| `FLEETOPS_MESSAGING_ENABLED` | Enciende o apaga publicador y lector | `true` |
| `SNS_TOPIC_ARN` | Topic donde se publica (vacío = no publica) | vacío |
| `SQS_QUEUE_URL` | Cola que se consume (vacía = no consume) | vacía |
| `AWS_REGION` | Región de SNS/SQS (`us-east-2` en producción) | `us-east-1` |
| `FLEETOPS_MESSAGING_ENDPOINT` | Solo local: LocalStack | — |
| `MANAGEMENT_SERVER_PORT` | Puerto de Actuator en producción | 18001 (en el compose de producción) |

En el EC2 están en `~/app/.env` (se crea desde `.env.example`). Después de cambiar una variable hay que recrear
el contenedor: `cd ~/app && ./deploy.sh $(cat .deployed_tag)`.

## Arquitectura hexagonal

```
co.edu.univalle.fleetops.vehicles
├── domain            Reglas del negocio. Sin Spring, JPA ni Lombok.
│   ├── model         Vehicle, VehicleBlock, VehicleDetails, StatusHistoryEntry y enums
│   ├── rule          VehicleStatusRule (prioridad de estados), VehicleValidationRules
│   └── exception     DomainException y errores con su código de error de la API
├── application       Casos de uso. Sin Spring, JPA ni Lombok.
│   ├── port.in       Un puerto de entrada por caso de uso, e IncomingEventHandler
│   ├── port.out      VehicleRepository, StatusHistoryRepository, DocumentValidityPort,
│   │                 ActiveAssignmentsPort, TransactionPort, EventOutbox, OutboxQueue,
│   │                 EventPublisher, ProcessedEventRepository, AppliedRouteRepository
│   ├── usecase       Implementaciones (clases simples, sin anotaciones)
│   ├── consumer      Un IncomingEventHandler por evento consumido
│   ├── event         PendingEvent, IncomingEvent, VehicleEvents (payloads) y EventData
│   ├── command/query/result   Entradas y salidas de los casos de uso
│   └── exception     Fallas de los puertos de salida
└── infrastructure    Todo lo que usa un framework
    ├── config        UseCaseConfig (composition root), ClockConfig (America/Bogota), OpenApiConfig,
    │                 AwsMessagingConfig y MessagingProperties
    ├── persistence   entity, repository (Spring Data), mapper, adapter
    ├── messaging     Sobre del evento, SnsEventPublisher, OutboxPublisherJob, SqsQueueListener, métricas
    ├── web           controller (VehicleController, VehicleHistoryController), dto, mapper,
    │                 error (GlobalExceptionHandler), filter (X-Correlation-Id)
    └── client        HttpDocumentValidityClient (G1, con circuit breaker) y AssignmentsHttpClient (G2)
```

`HexagonalArchTest` (ArchUnit) hace cumplir las reglas: `domain` y `application` no dependen de
`infrastructure` ni de Spring, Jakarta, Hibernate, Jackson, Lombok, AWS SDK o Micrometer; los puertos son
interfaces; los casos de uso no dependen entre sí; los controllers solo usan puertos de entrada; los adaptadores
implementan puertos de salida.

Decisiones:

- **Estado calculado** desde los bloqueos; nadie asigna `status` a mano.
- **Transacciones** por el puerto `TransactionPort`; las llamadas a otros servicios van fuera de la transacción.
- **Bloqueo optimista** con `version` dentro del adaptador; el dominio no lo conoce.
- **Errores** traducidos en un solo mapa (`STATUS_BY_CODE` en `GlobalExceptionHandler`).

## Correr en local

Requisitos: **JDK 21** y Docker (o Podman).

```bash
cp .env.example .env          # una sola vez: ponga un DB_PASS y URL con formato válido
docker compose up -d          # PostgreSQL (3050) y LocalStack (4566, SNS y SQS con topic y colas)
./gradlew bootRun             # API en el puerto 8085
```

Todo en contenedores (imagen `ms-vehiculos:local`):

```bash
docker compose --profile app up -d --build
docker compose --profile app down        # apagar (agregue -v para borrar la base local)
```

- Swagger: http://localhost:8085/swagger-ui.html. Disponibilidad: http://localhost:8085/ready.
- En `.env`, `DOCUMENTS_SERVICE_URL` y `ASSIGNMENTS_SERVICE_URL` deben ser URL válidas (por ejemplo
  `http://localhost:8081` y `http://localhost:8082`). Con los valores de ejemplo (`…:PUERTO`) la API no arranca
  (`InvalidUrlException: Bad authority`).
- `DB_PASS` solo se aplica la primera vez que se crea el volumen. Si cambia la contraseña: `docker compose down -v`.
- **Windows**: si LocalStack queda *unhealthy*, el script `localstack/init/ready.d/01-create-resources.sh` tiene
  saltos de línea de Windows. Conviértalo a LF con el bloque de abajo y no suba ese cambio.
- Sin LocalStack: `FLEETOPS_MESSAGING_ENABLED=false`.

```powershell
$p = "localstack\init\ready.d\01-create-resources.sh"
[IO.File]::WriteAllText($p, ([IO.File]::ReadAllText($p) -replace "`r`n", "`n"))
```
- `application-dev.yml` y `application-test.yml` están en `.gitignore`; las pruebas no los necesitan.

**JDK distinto de 21**: indíquelo en `~/.gradle/gradle.properties` (personal, nunca en el del proyecto):
`org.gradle.java.home=/ruta/a/su/jdk-21`.

**Podman**:

```bash
systemctl --user enable --now podman.socket
export DOCKER_HOST=unix://$XDG_RUNTIME_DIR/podman/podman.sock
export TESTCONTAINERS_RYUK_DISABLED=true
```

Agregue `unqualified-search-registries = ["docker.io"]` a `~/.config/containers/registries.conf`;
`HEALTHCHECK` solo funciona con `podman build --format docker`. El volumen de LocalStack lleva `:z` para SELinux.

## Calidad y pruebas

```bash
./gradlew clean build   # Checkstyle + pruebas + JaCoCo + bootJar
./gradlew check         # Checkstyle + pruebas + JaCoCo
```

| Control | Regla |
| --- | --- |
| Checkstyle | Líneas ≤ 120, Javadoc en métodos públicos, sin imports sin usar ni con `*` |
| JaCoCo | 100 % de líneas y ramas en `domain` y `application`; 80 % global |
| ArchUnit | Reglas de la arquitectura hexagonal |
| Pruebas | Más de 60 clases de prueba (más de 500 ejecuciones): unitarias con Mockito, integración con PostgreSQL real (Testcontainers), mensajería con LocalStack y servidores HTTP reales para los clientes de G1 y G2 |
| SonarCloud | Análisis en cada PR y en `dev`/`main` |

Reporte HTML en `build/jacocoHtml/index.html`. `OutboxToSnsIntegrationTest` puede fallar de forma
intermitente según el orden de las pruebas (lee una cola compartida); corrida sola pasa.

## CI/CD y despliegue

Flujo de ramas: rama personal → PR a `dev` (corre CI) → PR de `dev` a `main` (al fusionar corre CD). Nadie hace
push directo a `dev` ni a `main`.

| Workflow | Cuándo | Qué hace |
| --- | --- | --- |
| `ci.yml` | PR y push a `dev` o `main` | `./gradlew check`, `bootJar`, reporte JaCoCo y análisis de SonarCloud |
| `cd.yml` | Push a `main` | Construye la imagen, la sube a Docker Hub con el **SHA del commit** como tag, copia `docker-compose.prod.yml` y `deploy.sh` al EC2 y ejecuta `./deploy.sh <sha>` |
| `test-ssh.yml` | Manual | Prueba la conexión SSH al EC2 |

`deploy.sh` levanta la imagen, espera hasta 90 s a que `GET /ready` responda y, si no responde, vuelve a la
versión anterior (`~/app/.deployed_tag`) y falla. Flyway aplica las migraciones al arrancar.

*Secrets* de GitHub: `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `EC2_HOST`, `EC2_USER`, `EC2_SSH_KEY` y
`SONAR_TOKEN`.

## Operación: comandos útiles

Todos en el EC2 (`ssh ec2-user@3.128.89.205` con la llave del equipo), salvo que se indique.

| Para | Comando |
| --- | --- |
| Ver si el servicio está arriba (desde cualquier lado) | `curl -s https://fleetops-vehiculos.duckdns.org/ready` |
| Logs de la API | `docker logs vehiculos_api_prod --since 30m` |
| Eventos recibidos de otros grupos | `docker logs vehiculos_api_prod --since 3h 2>&1 \| grep -E "Event \|event_type\|not processed"` |
| Estado de la mensajería al arrancar | `docker logs vehiculos_api_prod 2>&1 \| grep -E "Messaging:\|vehicles queue"` |
| Últimos eventos publicados | `docker exec vehiculos_postgres_prod sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "SELECT event_type, status, created_at, published_at - created_at AS demora FROM outbox_events ORDER BY created_at DESC LIMIT 5;"'` |
| URL de otros servicios configuradas | `grep SERVICE_URL ~/app/.env` |
| Recargar el contenedor tras cambiar el `.env` | `cd ~/app && ./deploy.sh $(cat .deployed_tag)` |
| Volver a una versión anterior | `cd ~/app && ./deploy.sh <sha_anterior>` |
| Copia de seguridad de la base | `docker exec vehiculos_postgres_prod sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB"' > respaldo.sql` |
| Comprobar el dominio | `nslookup fleetops-vehiculos.duckdns.org 8.8.8.8` → `3.128.89.205` |

Si la instancia está detenida (por ejemplo, para ahorrar créditos), se inicia desde la consola (EC2 →
Instancias → Estado de la instancia → **Iniciar instancia**; nunca "Terminar"). Conserva la misma IP y los
contenedores arrancan solos.

## Cómo agregar un endpoint

Ejemplos de referencia: `POST /vehicles` y `GET /vehicles/{id}/history`. En `domain` y `application` no hay
Spring, JPA, Jackson ni Lombok; el controller solo traduce HTTP ↔ caso de uso.

1. **Puerto de entrada** en `application/port/in` (una interfaz con `execute`), con su comando o consulta
   (`application/command` o `application/query`) y su resultado (`application/result`).
2. **Caso de uso** en `application/usecase`: clase simple que recibe los puertos de salida por constructor,
   valida, decide y persiste dentro de `transaction.execute(...)` si escribe.
3. **Puerto de salida** en `application/port/out` y su adaptador en `infrastructure` si hace falta algo externo.
4. **Bean** en `infrastructure/config/UseCaseConfig`.
5. **Controller** en `infrastructure/web/controller`: inyecta el puerto de entrada, convierte con
   `VehicleWebMapper` y documenta con `@Operation`/`@ApiResponse` (incluidos 401/403 del gateway). Códigos de
   error nuevos van en `STATUS_BY_CODE`.
6. **DTO** `record` en camelCase (Jackson los publica en snake_case); fechas en GMT-5; ids de ruta como `String`
   validados con `parseUuid` (404 si no son UUID).
7. **Pruebas**: unitaria del caso de uso (100 % de ramas), integración con `PostgresIntegrationTest` + MockMvc, y
   del mapper si valida parámetros.
8. **Gateway**: crear la ruta y su integración (`https://fleetops-vehiculos.duckdns.org/…`), asociar
   `fleetops-authorizer` y pedir al administrador del gateway la línea del catálogo con sus roles.

Al terminar: `./gradlew clean build` en verde.

## Estado del proyecto

### Hecho

- [x] Dominio con estado calculado por bloqueos, validaciones y versión de negocio
- [x] `POST /vehicles`, `GET /vehicles` (filtros, paginación y `summary`), `GET /vehicles/{id}`, `PUT /vehicles/{id}`
- [x] `PUT /vehicles/{id}/status` (paso a mantenimiento, idempotente)
- [x] `DELETE /vehicles/{id}` con consulta a Asignaciones — **conectado y probado en producción**
- [x] `GET /vehicles?valid_until=…` con consulta a Documentación y circuit breaker — **conectado y probado en producción**
- [x] `GET /vehicles/{id}/history` — **desplegado y probado**
- [x] Formato común de errores, `X-Correlation-Id`, Swagger con 401/403 del gateway
- [x] Persistencia con Flyway V1–V7 y carga inicial de 250 vehículos
- [x] Outbox transaccional y publicación de los 5 eventos en SNS
- [x] Consumo de los 6 eventos de otros grupos por SQS, con idempotencia y DLQ
- [x] Suscripción activa al topic de Documentación (G1)
- [x] Topic con permisos por cuenta; Asignaciones (G2) y Documentación (G1) suscritos
- [x] Arquitectura hexagonal verificada con ArchUnit; cobertura 100 % en dominio y aplicación
- [x] Docker, CI (Checkstyle, pruebas, JaCoCo, SonarCloud) y CD a EC2 con rollback automático
- [x] EC2 con Elastic IP, DuckDNS, Nginx y HTTPS con renovación automática
- [x] Swagger funcionando por HTTPS (encabezados reenviados por Nginx)
- [x] Rutas en el API Gateway con el autorizador de Cognito: `POST /vehicles`, `GET /vehicles`, `GET /vehicles/{id}`, `PUT /vehicles/{id}`, `DELETE /vehicles/{id}` y `GET /vehicles/{id}/history`
- [x] Catálogo de roles: `DELETE` probado por el gateway (200 con FLEET_ADMIN); EMPLOYEE en el detalle y MANAGEMENT en el listado
- [x] Eliminada la llave `X-Api-Key` (código, gateway y `.env`)
- [x] Monitoreo con Prometheus (máquina, contenedores y API)
- [x] Informe de seguridad con OWASP ZAP y Strix
