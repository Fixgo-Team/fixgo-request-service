package co.fixgo.request.controllers;

import co.fixgo.request.dto.ApiResponse;
import co.fixgo.request.dto.CancelRequestDTO;
import co.fixgo.request.dto.ChangeStatusDTO;
import co.fixgo.request.dto.ConvertRequestDTO;
import co.fixgo.request.dto.CreateRequestDTO;
import co.fixgo.request.dto.RequestResponseDTO;
import co.fixgo.request.dto.StatusChangeDTO;
import co.fixgo.request.dto.UpdateRequestDTO;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.security.CurrentActorProvider;
import co.fixgo.request.services.RequestService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * Endpoints de solicitudes. Solo recibe DTO y responde ApiResponse; no tiene try-catch:
 * los errores los atrapa GlobalExceptionHandler.
 */
@RestController
@RequestMapping("/api/v1/requests")
@Tag(name = "Requests", description = "Solicitudes urgentes y programadas (módulo 3)")
public class RequestController {

    private final RequestService requestService;
    private final CurrentActorProvider actorProvider;

    public RequestController(RequestService requestService, CurrentActorProvider actorProvider) {
        this.requestService = requestService;
        this.actorProvider = actorProvider;
    }

    @GetMapping
    @Operation(summary = "Listar solicitudes", description = "RF4.1. El cliente ve las suyas, el profesional las que tiene asignadas y el administrador todas "
                    + "(solo el administrador puede filtrar por cliente). RF4.5: filtros opcionales por estado, subservicio y fecha de "
                    + "creación (from y to en aaaa-mm-dd, inclusive, hora de Colombia).")
    public ResponseEntity<ApiResponse<List<RequestResponseDTO>>> findAll(
            @RequestParam(required = false) Long clientId,
            @RequestParam(required = false) RequestStatus status,
            @RequestParam(required = false) Long serviceTypeId,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to) {
        return ResponseEntity.ok(new ApiResponse<>(
                requestService.findAll(clientId, status, serviceTypeId, from, to, actorProvider.current())));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consultar una solicitud", description = "RF4.6. Solo el dueño, el profesional asignado o un administrador; si no, 403.")
    public ResponseEntity<ApiResponse<RequestResponseDTO>> findById(@PathVariable Long id) {
        return ResponseEntity.ok(new ApiResponse<>(requestService.findById(id, actorProvider.current())));
    }

    @PostMapping
    @Operation(summary = "Crear una solicitud",
            description = "RF3.1 (URGENT, requiere latitud y longitud) y RF3.2 (SCHEDULED, requiere dirección y zona). Solo CLIENT; el dueño es el cliente del token. "
                    + "Responde 201 con la cabecera Location de la solicitud creada.")
    public ResponseEntity<ApiResponse<RequestResponseDTO>> create(@Valid @RequestBody CreateRequestDTO dto) {
        RequestResponseDTO created = requestService.create(dto, actorProvider.current());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.getId()).toUri();
        return ResponseEntity.created(location).body(new ApiResponse<>(created));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Actualizar una solicitud", description = "RF3.3. Solo el cliente dueño y solo en estado PENDING u OPEN.")
    public ResponseEntity<ApiResponse<RequestResponseDTO>> update(@PathVariable Long id,
                                                                  @Valid @RequestBody UpdateRequestDTO dto) {
        return ResponseEntity.ok(new ApiResponse<>(requestService.update(id, dto, actorProvider.current())));
    }

    @PatchMapping("/{id}/cancel")
    @Operation(summary = "Cancelar una solicitud",
            description = "RF3.4 y RN-08. Borrado lógico: pasa a CANCELLED con motivo; nunca se elimina.")
    public ResponseEntity<ApiResponse<RequestResponseDTO>> cancel(@PathVariable Long id,
                                                                  @Valid @RequestBody CancelRequestDTO dto) {
        return ResponseEntity.ok(new ApiResponse<>(requestService.cancel(id, dto, actorProvider.current())));
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "Cambiar el estado de una solicitud",
            description = "RF4.2 y tabla 26. PENDING a ACCEPTED: el profesional acepta la urgencia o el sistema (SERVICE) "
                    + "la asigna con providerId. ACCEPTED a ON_THE_WAY a IN_PROGRESS: solo el profesional asignado. "
                    + "IN_PROGRESS a COMPLETED (RN-05) y OPEN a EXPIRED (RF3.9): solo el sistema. "
                    + "Para cancelar usa /cancel; una programada se acepta aceptando una cotización.")
    public ResponseEntity<ApiResponse<RequestResponseDTO>> changeStatus(@PathVariable Long id,
                                                                        @Valid @RequestBody ChangeStatusDTO dto) {
        return ResponseEntity.ok(new ApiResponse<>(requestService.changeStatus(id, dto, actorProvider.current())));
    }

    @PatchMapping("/{id}/convert")
    @Operation(summary = "Convertir una urgencia en programada",
            description = "RF3.6. Solo el cliente dueño y solo si la urgencia sigue PENDING. Pasa a OPEN con dirección, "
                    + "zona y franjas; se retiran las ofertas de dispatch y se avisa a los profesionales.")
    public ResponseEntity<ApiResponse<RequestResponseDTO>> convert(@PathVariable Long id,
                                                                   @Valid @RequestBody ConvertRequestDTO dto) {
        return ResponseEntity.ok(new ApiResponse<>(requestService.convertToScheduled(id, dto, actorProvider.current())));
    }

    @GetMapping("/{id}/history")
    @Operation(summary = "Historial de estados de una solicitud",
            description = "RF4.6 y RN-08. El cliente dueño, el profesional asignado, el administrador y el sistema. "
                    + "Del cambio más antiguo al más reciente; fromStatus es null en la creación.")
    public ResponseEntity<ApiResponse<List<StatusChangeDTO>>> findHistory(@PathVariable Long id) {
        return ResponseEntity.ok(new ApiResponse<>(requestService.findHistory(id, actorProvider.current())));
    }

    @PostMapping("/{id}/unanswered")
    @Operation(summary = "Avisar que nadie aceptó una urgencia",
            description = "RF3.6. Solo SERVICE (dispatch-matchmaking). Avisa al cliente para que convierta o cancele; "
                    + "la urgencia sigue PENDING. Responde 409 si ya no es una urgencia esperando profesional.")
    public ResponseEntity<ApiResponse<RequestResponseDTO>> markUnanswered(@PathVariable Long id) {
        return ResponseEntity.ok(new ApiResponse<>(requestService.markUnanswered(id, actorProvider.current())));
    }
}
