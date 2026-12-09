# fixgo-request-service

Microservicio de solicitudes de FixGo: solicitudes urgentes y programadas, cotizaciones y mensajes.

| Dato | Valor |
|---|---|
| Módulos del SRS v3.1 | 3 (RF3.1–RF3.4 y RF3.6–RF3.9; el emparejamiento RF3.5 es de `dispatch-matchmaking`) y RF5.4 (mensajes) |
| Puerto | `8084` |
| Base de datos | MySQL 8 · `fixgo_request` |
| Stack | Java 17, Spring Boot 4.1, Spring Data JPA, Flyway, springdoc-openapi |
| Responsable | Mateo Esteban Ramirez Garzon |

## Requisitos

- JDK 17 o superior
- Maven: no hace falta instalarlo, el repo incluye Maven Wrapper (`mvnw` / `mvnw.cmd`, Maven 3.9)
- Docker y Docker Compose (también lo usan las pruebas de integración con Testcontainers)

## Ejecutar con Docker

```bash
cp .env.example .env      # completa las contraseñas
docker compose up --build
```

## Ejecutar en local (sin Docker para la API)

```bash
docker compose up -d request-db
./mvnw spring-boot:run      # en Windows: .\mvnw.cmd spring-boot:run
```

## Pruebas

```bash
./mvnw verify               # en Windows: .\mvnw.cmd verify
```

`verify` ejecuta las pruebas unitarias (`*Test`), las de integración (`*IT`, con un MySQL 8 real en Testcontainers, requieren Docker) y el control de cobertura de JaCoCo: mínimo 80 % de líneas en todo el servicio y 90 % en `services`, `policies` y `models`. Si no se alcanza, el build falla. El informe queda en `target/site/jacoco/index.html`.

## Seguridad

Todos los endpoints (salvo Swagger y `/actuator/health`) exigen un JWT de Firebase Authentication en la cabecera `Authorization: Bearer <token>` (RNF-15). El servicio solo valida el token (firma, emisor, audiencia y vencimiento); el permiso de cada operación se verifica en la capa `services` según el rol y la relación con la solicitud (RNF-16).

| Variable | Para qué sirve | Valor por defecto |
|---|---|---|
| `FIREBASE_PROJECT_ID` | Proyecto de Firebase: define el emisor `https://securetoken.google.com/<id>` y la audiencia | `fixgo-dev` |
| `JWT_ISSUER_URI` | Otro emisor de tokens (opcional) | emisor de Firebase |
| `JWT_USER_ID_CLAIM` | Claim con el id numérico de la cuenta | `userId` |
| `JWT_ROLE_CLAIM` | Claim con el rol: `CLIENT`, `PROVIDER`, `ADMIN` o `SERVICE` | `role` |

> Los nombres de los claims son **provisionales**: cómo el sujeto de Firebase se asocia al id numérico de la cuenta está pendiente (Q-004). El rol `SERVICE` (llamadas internas entre servicios) también es provisional (Q-016).

| Operación | Quién puede |
|---|---|
| `POST` crear, `PUT` actualizar | Solo el `CLIENT` dueño (el cliente sale del token, no del cuerpo) |
| `GET /{id}` | Dueño, profesional asignado o `ADMIN`; si no, 403 |
| `GET` lista | Cada quien ve solo lo propio (cliente: las suyas; profesional: las asignadas); `ADMIN` ve todo y puede filtrar por cliente |
| `PATCH /{id}/cancel` | Dueño, profesional asignado, `ADMIN` o el sistema (`SERVICE`); ver estados abajo |
| `/actuator/**` (salvo `health`) | Solo `ADMIN` |

Sin token o con token inválido responde `401 UNAUTHORIZED`; con token válido pero sin permiso, `403 FORBIDDEN`, ambos con el wrapper `ApiResponse`.

## Endpoints de solicitudes

| Método | Ruta | Requisito | Respuesta OK |
|---|---|---|---|
| `GET` | `/api/v1/requests?clientId=&status=&serviceTypeId=&from=&to=` | RF4.1, RF4.5 (`from` y `to` en `aaaa-mm-dd`, inclusive, hora de Colombia) | 200 |
| `GET` | `/api/v1/requests/{id}/history` | RF4.6, RN-08: cambios de estado con quién, cuándo y motivo | 200 |
| `GET` | `/api/v1/requests/{id}` | RF4.6 | 200 |
| `POST` | `/api/v1/requests` | RF3.1, RF3.2 (programada: dirección y `zoneId` obligatorios) | 201 + cabecera `Location` |
| `PUT` | `/api/v1/requests/{id}` | RF3.3 (solo `PENDING` u `OPEN`) | 200 |
| `PATCH` | `/api/v1/requests/{id}/cancel` | RF3.4, RN-08 (borrado lógico) | 200 |
| `PATCH` | `/api/v1/requests/{id}/convert` | RF3.6: el cliente dueño convierte su urgencia `PENDING` en programada `OPEN` con `address`, `zoneId` y `dateSlots`; se retiran las ofertas de dispatch | 200 |
| `PATCH` | `/api/v1/requests/{id}/status` | RF4.2, tabla 26 (ver «Cambio de estado») | 200 |
| `POST` | `/api/v1/requests/{id}/unanswered` | RF3.6. Solo `SERVICE` (dispatch): nadie aceptó la urgencia; se avisa al cliente y sigue `PENDING`. 409 si ya no espera profesional | 200 |

### Cambio de estado

`PATCH /api/v1/requests/{id}/status` con `{"status": "...", "providerId": ...}`:

| Cambio | Quién | Nota |
|---|---|---|
| `PENDING` → `ACCEPTED` | El profesional que acepta la urgencia, o el sistema (`SERVICE`, dispatch) con `providerId` | RF3.5: el profesional queda asignado |
| `ACCEPTED` → `ON_THE_WAY` → `IN_PROGRESS` | Solo el profesional asignado, paso a paso | RF4.2 |
| `IN_PROGRESS` → `COMPLETED` | Solo el sistema (technical-execution, al registrar el informe) | RN-05 |
| `OPEN` → `EXPIRED` | Solo el sistema (temporizador de 7 días) | RF3.9 |

No se usa para cancelar (`409 USE_CANCEL_ENDPOINT`), ni para aceptar una programada (`409 USE_QUOTE_ACCEPTANCE`: se acepta una cotización). Convertir una urgencia en programada (RF3.6) todavía no está disponible (`409 CONVERSION_NOT_AVAILABLE`).

## Endpoints de cotizaciones

| Método | Ruta | Requisito | Quién | Respuesta OK |
|---|---|---|---|---|
| `POST` | `/api/v1/requests/{id}/quotes` | RF3.7 | `PROVIDER` (una por solicitud) | 201 + `Location` |
| `GET` | `/api/v1/requests/{id}/quotes` | RF3.8 | Cliente dueño y `ADMIN` ven todas; cada profesional, solo la suya | 200 |
| `POST` | `/api/v1/requests/{id}/quotes/{quoteId}/accept` | RF3.8, RN-04 | Cliente dueño | 200 (la solicitud) |

Reglas: solo se cotiza una **programada** en `OPEN`; la fecha propuesta va **dentro de una franja** del cliente; la validez es futura y de **máximo 7 días**. Al aceptar, las demás cotizaciones abiertas pasan a `REJECTED`, la solicitud pasa a `ACCEPTED` con el profesional asignado y el precio como `agreedValue` (RN-09). Al **editar** una programada sus cotizaciones abiertas pasan a `OUTDATED` (RF3.3) y al **cancelarla**, a `REJECTED`.

La base de datos respalda las reglas (BD-05, migración `V4`): `UNIQUE (request_id, provider_id)` y una columna generada con `UNIQUE` que permite **una sola cotización aceptada por solicitud** (RN-04).

Ejemplo (`POST`, como profesional):

```json
{
  "dateSlotId": 20,
  "price": 120000.00,
  "proposedDate": "2026-12-10T14:00:00Z",
  "durationMinutes": 90,
  "validUntil": "2026-12-12T23:59:00Z"
}
```

### Estados y cancelación

Los cambios de estado siguen la tabla 26 del SRS v3.1 y los decide `RequestTransitionPolicy` (paquete `policies`); `RequestStatus.allowedTargets()` define a qué estados se puede pasar desde cada uno:

| Desde | Hacia |
|---|---|
| `PENDING` | `ACCEPTED`, `OPEN`, `CANCELLED` |
| `OPEN` | `ACCEPTED`, `EXPIRED`, `CANCELLED` |
| `ACCEPTED` | `ON_THE_WAY`, `CANCELLED` |
| `ON_THE_WAY` | `IN_PROGRESS`, `CANCELLED` |
| `IN_PROGRESS` | `COMPLETED`, `CANCELLED` |
| `COMPLETED`, `CANCELLED`, `EXPIRED` | ninguno (la reapertura por garantía, RF4.9, está bloqueada por Q-033) |

Quién puede cancelar (RF3.4, siempre con motivo): el cliente dueño en `PENDING`, `OPEN`, `ACCEPTED` y `ON_THE_WAY`; el profesional asignado en `ACCEPTED` y `ON_THE_WAY`; el `ADMIN` y el sistema en cualquier estado no final, incluido `IN_PROGRESS`. Si el actor ya no puede cancelar responde `409 REQUEST_NOT_CANCELLABLE`; una transición que la tabla no permite, `409 INVALID_STATUS_TRANSITION`; un rol que no le corresponde, `403`.

Los subservicios que exigen datos del vehículo (`requiresVehicleData`) validan placa, marca y tipo con `VehicleDataPolicy`: `400 VEHICLE_DATA_REQUIRED` con el detalle de cada campo faltante.

Ejemplo para probar en Swagger (`POST`, solicitud urgente; el cliente se toma del token):

```json
{
  "serviceTypeId": 7,
  "mode": "URGENT",
  "description": "El carro no enciende",
  "latitude": 2.9273,
  "longitude": -75.2819,
  "vehiclePlate": "ABC123",
  "vehicleBrand": "Chevrolet",
  "vehicleType": "Automóvil"
}
```

Los identificadores son numéricos (`BIGINT`, BD-02). En una solicitud urgente, `agreedValue` guarda el precio de referencia del subservicio al crearla (RN-09).

> Mientras `catalog-provider-service` y `notification-service` publican su API, se usan `FakeCatalogClient` y `FakeNotificationClient` (paquete `clients`). Se reemplazan sin tocar el servicio ni el controlador.

### Auditoría (RF7.1, BD-06)

`audit_log` tiene la misma estructura que en los demás servicios: usuario, rol, acción, módulo, entidad, resultado, detalle, IP y fecha. Solo admite inserciones: el repositorio no ofrece métodos para editar ni borrar.

- **Qué se registra:** cada cambio de estado (`REQUEST_CREATED`, `STATUS_<estado>`), la edición de una solicitud (`REQUEST_UPDATED`), cada cotización nueva (`QUOTE_CREATED`), cada mensaje (`MESSAGE_SENT`) y las fotos (`PHOTO_ADDED`, `PHOTO_REMOVED`).
- **Consulta:** `GET /api/v1/audit?from=&to=&userId=&action=&module=&limit=`. Solo la pueden usar `ADMIN` y `SERVICE`, este último para que `auth-service` combine la auditoría de todos los servicios. Devuelve del registro más reciente al más antiguo, con un máximo de 500.

### Fotos (RF3.1, RF3.2)

| Método | Ruta | Quién | Respuesta |
|---|---|---|---|
| `POST` | `/api/v1/requests/{id}/photos` con `{fileUrl}` | El cliente dueño, con la solicitud `PENDING` u `OPEN` | 201 |
| `GET` | `/api/v1/requests/{id}/photos` | El dueño, el profesional asignado, el administrador y, mientras está abierta, cualquier profesional | 200 |
| `DELETE` | `/api/v1/requests/{id}/photos/{photoId}` | El cliente dueño, con la solicitud `PENDING` u `OPEN` | 204 |

- **Límite:** máximo 3 fotos en una urgencia y 5 en una programada (409 `PHOTO_LIMIT`).
- **Base de datos:** la tabla garantiza posiciones únicas, de 1 a 5.
- **Archivo:** `fileUrl` es la dirección `https` del archivo ya subido al almacenamiento (ADR-007).

### Chat (RF5.4)

| Método | Ruta | Quién | Respuesta |
|---|---|---|---|
| `POST` | `/api/v1/requests/{id}/messages` | El cliente dueño (con `providerId`) o un profesional que cotizó o está asignado | 201 |
| `GET` | `/api/v1/requests/{id}/messages?providerId=` | El cliente dueño y el administrador (con `providerId`); el profesional lee la suya | 200 |

- **Una conversación por pareja:** cada profesional tiene su propia conversación con el cliente.
- **Contenido:** el cuerpo `{providerId, body, photoUrl}` lleva texto, foto (dirección `https` ya subida) o ambos.
- **Aviso:** la otra parte recibe una notificación de cada mensaje nuevo.
- **Cierre:** el chat se cierra cuando la solicitud se completa, se cancela o vence (409 `CHAT_CLOSED`). Lo ya escrito se puede seguir leyendo.

### Plazos automáticos (RF3.9)

Los plazos se guardan en la tabla `request_deadlines` y no en memoria (RNF-29), así que cualquier instancia puede cumplirlos.
- **Vencimiento de una programada:** si no tiene cotización aceptada, pasa a `EXPIRED` a los 7 días de crearse o convertirse. Sus cotizaciones abiertas también vencen y se avisa al cliente.
- **Cotizaciones vencidas:** una cotización abierta cuya fecha `validUntil` ya pasó queda `EXPIRED`.
- **Cuándo se revisa:** el temporizador corre cada 60 s y procesa cada plazo con su fila bloqueada (`SKIP LOCKED`), así dos instancias no cumplen el mismo plazo.

| Variable | Por defecto |
|---|---|
| `SCHEDULED_EXPIRY` | `7d` |
| `DEADLINES_SCHEDULER_ENABLED` | `true` |
| `DEADLINES_SCHEDULER_DELAY` | `60s` |

### Conexión con dispatch-matchmaking

`DispatchRestClient` llama a dispatch para emparejar cada urgencia nueva (`POST /api/v1/matchings`) y para retirar sus ofertas al cancelarla (`POST /api/v1/matchings/{id}/withdraw`). Dispatch, a su vez, llama a este servicio para asignar al profesional (`PATCH .../status`) y para avisar una urgencia sin respuesta (`POST .../unanswered`).

| Variable | Para qué | Si falta |
|---|---|---|
| `DISPATCH_BASE_URL` | Dirección de dispatch, por ejemplo `http://dispatch-service:8087` | Se usa `FakeDispatchClient`, que solo escribe en el log |
| `SERVICE_TOKEN` | JWT con rol `SERVICE` que se envía como `Authorization: Bearer` | Las llamadas van sin token |
| `CLIENTS_TIMEOUT` | Tiempo máximo por llamada | `2s` (RNF-12) |

Si dispatch no responde a tiempo o responde con error, la operación no se guarda y la API responde `503 DEPENDENCY_UNAVAILABLE`. `SERVICE_TOKEN` es provisional hasta que se defina la autenticación entre servicios (Q-016).

## Endpoints de soporte

| Recurso | URL |
|---|---|
| Swagger UI | http://localhost:8084/swagger-ui.html |
| Contrato OpenAPI | http://localhost:8084/v3/api-docs |
| Salud | http://localhost:8084/actuator/health |

## Estructura de paquetes

Se sigue la misma convención de los proyectos anteriores del equipo (paquetes en plural):

```
co.fixgo.request
├── controllers    REST: solo recibe DTO y responde DTO       → RequestController
├── dto            objetos de entrada y salida                → ApiResponse, CreateRequestDTO
├── mappers        DTO ↔ entidad                              → RequestMapper
├── services       interfaces de negocio                      → RequestService
│   └── impl       implementaciones                           → RequestServiceImpl
├── policies       estrategias por subservicio                → VehicleDataPolicy
├── clients        clientes REST hacia otros servicios        → CatalogRestClient
├── repositories   Spring Data JPA                            → ServiceRequestRepository
├── models         entidades propias                          → ServiceRequest, Quote
├── security       identidad del JWT y errores 401/403        → CurrentActor, JwtCurrentActorProvider
├── exceptions     errores de negocio y manejador global      → GlobalExceptionHandler, BusinessRuleException
└── config         configuración transversal                  → OpenApiConfig, SecurityConfig, ClockConfig
```

## Formato de respuesta (wrapper `ApiResponse<T>`)

Todos los endpoints responden con la misma raíz: `success`, `data`, `error` y `meta`. El código HTTP de la cabecera siempre coincide con el contenido del JSON.

Éxito (`201 Created`):

```json
{
  "success": true,
  "data": { "...": "recurso creado" },
  "error": null,
  "meta": { "timestamp": "2026-11-12T01:30:00Z", "apiVersion": "v1.0" }
}
```

Error de validación (`400 Bad Request`):

```json
{
  "success": false,
  "data": null,
  "error": {
    "code": "VALIDATION_ERROR",
    "message": "Los datos enviados son inválidos.",
    "details": { "description": "La descripción es obligatoria." }
  },
  "meta": { "timestamp": "2026-11-12T01:31:00Z", "apiVersion": "v1.0" }
}
```

| HTTP | `error.code` | Cuándo |
|---|---|---|
| 400 | `VALIDATION_ERROR` | Uno o más campos no cumplen las validaciones del DTO (cada campo en `details`) |
| 400 | `VEHICLE_DATA_REQUIRED` | El subservicio exige placa, marca y tipo de vehículo y falta alguno |
| 400 | `MALFORMED_REQUEST` | JSON mal formado, tipo de dato incorrecto o parámetro ausente |
| 401 | `UNAUTHORIZED` | Sin token o con token inválido o vencido |
| 403 | `FORBIDDEN` | Token válido, pero el rol o la propiedad del recurso no permiten la operación |
| 404 | `RESOURCE_NOT_FOUND` / `ROUTE_NOT_FOUND` | El recurso o la ruta no existen |
| 405 | `METHOD_NOT_ALLOWED` | Método HTTP no permitido en la ruta |
| 409 | `BUSINESS_RULE_VIOLATION` o el código de la regla (ej. `QUOTE_ALREADY_ACCEPTED`) | Se incumple una regla de negocio o una transición de estado |
| 409 | `INVALID_STATUS_TRANSITION` / `REQUEST_NOT_CANCELLABLE` | La tabla de estados no permite el cambio, o el actor ya no puede cancelar en ese estado |
| 409 | `QUOTE_ALREADY_SENT` / `QUOTE_NOT_OPEN` / `QUOTE_EXPIRED` / `REQUEST_NOT_QUOTABLE` | Reglas de las cotizaciones (RF3.7, RF3.8) |
| 503 | `DEPENDENCY_UNAVAILABLE` | Un servicio del que depende la operación (por ejemplo dispatch) no respondió a tiempo (RNF-12) |
| 409 | `DATA_INTEGRITY_VIOLATION` | La base de datos rechazó la operación por una restricción (BD-05) |
| 500 | `INTERNAL_ERROR` | Error inesperado (el detalle solo queda en el log, nunca el stack trace) |

## Convenciones

- Código, contratos y commits en inglés; mensajes al usuario y documentación en español.
- Commits con *Conventional Commits* (`feat:`, `fix:`, `refactor:`, `docs:`, `chore:`).
- Fechas en ISO 8601 y UTC en la API; el tiempo se lee de un `Clock` inyectado, nunca de `Instant.now()` en la lógica de negocio.
- Cambios de esquema solo con migraciones Flyway en `src/main/resources/db/migration` (`V1__`, `V2__`…).
