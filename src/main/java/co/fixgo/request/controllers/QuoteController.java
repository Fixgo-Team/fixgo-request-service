package co.fixgo.request.controllers;

import co.fixgo.request.dto.ApiResponse;
import co.fixgo.request.dto.CreateQuoteDTO;
import co.fixgo.request.dto.QuoteResponseDTO;
import co.fixgo.request.dto.RequestResponseDTO;
import co.fixgo.request.security.CurrentActorProvider;
import co.fixgo.request.services.QuoteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * Endpoints de las cotizaciones de una solicitud programada. Solo recibe DTO y responde ApiResponse.
 */
@RestController
@RequestMapping("/api/v1/requests/{requestId}/quotes")
@Tag(name = "Quotes", description = "Cotizaciones de las solicitudes programadas (RF3.7, RF3.8)")
public class QuoteController {

    private final QuoteService quoteService;
    private final CurrentActorProvider actorProvider;

    public QuoteController(QuoteService quoteService, CurrentActorProvider actorProvider) {
        this.quoteService = quoteService;
        this.actorProvider = actorProvider;
    }

    @PostMapping
    @Operation(summary = "Enviar una cotización",
            description = "RF3.7. Solo PROVIDER, una por solicitud; la fecha propuesta va dentro de una franja del cliente "
                    + "y la validez es de máximo 7 días. Responde 201 con la cabecera Location.")
    public ResponseEntity<ApiResponse<QuoteResponseDTO>> create(@PathVariable Long requestId,
                                                                @Valid @RequestBody CreateQuoteDTO dto) {
        QuoteResponseDTO created = quoteService.create(requestId, dto, actorProvider.current());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.getId()).toUri();
        return ResponseEntity.created(location).body(new ApiResponse<>(created));
    }

    @GetMapping
    @Operation(summary = "Listar las cotizaciones de una solicitud",
            description = "RF3.8. El cliente dueño y el administrador ven todas; cada profesional, solo la suya.")
    public ResponseEntity<ApiResponse<List<QuoteResponseDTO>>> findAll(@PathVariable Long requestId) {
        return ResponseEntity.ok(new ApiResponse<>(quoteService.findByRequest(requestId, actorProvider.current())));
    }

    @PostMapping("/{quoteId}/accept")
    @Operation(summary = "Aceptar una cotización",
            description = "RF3.8 y RN-04. Solo el cliente dueño; las demás se rechazan, el profesional queda asignado "
                    + "y la solicitud pasa a ACCEPTED con el precio como valor acordado.")
    public ResponseEntity<ApiResponse<RequestResponseDTO>> accept(@PathVariable Long requestId,
                                                                  @PathVariable Long quoteId) {
        return ResponseEntity.ok(new ApiResponse<>(quoteService.accept(requestId, quoteId, actorProvider.current())));
    }
}
