package co.fixgo.request.controllers;

import co.fixgo.request.dto.ApiResponse;
import co.fixgo.request.dto.MessageResponseDTO;
import co.fixgo.request.dto.SendMessageDTO;
import co.fixgo.request.security.CurrentActorProvider;
import co.fixgo.request.services.MessageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Chat entre el cliente y cada profesional de una solicitud (RF5.4, IU-10).
 */
@RestController
@RequestMapping("/api/v1/requests/{requestId}/messages")
@Tag(name = "Messages", description = "Chat cliente–profesional (RF5.4)")
public class MessageController {

    private final MessageService messageService;
    private final CurrentActorProvider actorProvider;

    public MessageController(MessageService messageService, CurrentActorProvider actorProvider) {
        this.messageService = messageService;
        this.actorProvider = actorProvider;
    }

    @PostMapping
    @Operation(summary = "Enviar un mensaje",
            description = "RF5.4. El cliente dueño indica providerId; el profesional escribe en su propia conversación. "
                    + "Texto, foto (https) o ambos. 409 CHAT_CLOSED si la solicitud terminó, se canceló o venció.")
    public ResponseEntity<ApiResponse<MessageResponseDTO>> send(@PathVariable Long requestId,
                                                                @Valid @RequestBody SendMessageDTO dto) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>(messageService.send(requestId, dto, actorProvider.current())));
    }

    @GetMapping
    @Operation(summary = "Leer una conversación",
            description = "RF5.4. El cliente dueño y el administrador indican providerId; el profesional lee la suya.")
    public ResponseEntity<ApiResponse<List<MessageResponseDTO>>> findConversation(
            @PathVariable Long requestId, @RequestParam(required = false) Long providerId) {
        return ResponseEntity.ok(new ApiResponse<>(
                messageService.findConversation(requestId, providerId, actorProvider.current())));
    }
}
