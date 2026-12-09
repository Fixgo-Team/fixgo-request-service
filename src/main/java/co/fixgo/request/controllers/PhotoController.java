package co.fixgo.request.controllers;

import co.fixgo.request.dto.AddPhotoDTO;
import co.fixgo.request.dto.ApiResponse;
import co.fixgo.request.dto.PhotoResponseDTO;
import co.fixgo.request.security.CurrentActorProvider;
import co.fixgo.request.services.PhotoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Fotos de una solicitud (RF3.1, RF3.2).
 */
@RestController
@RequestMapping("/api/v1/requests/{requestId}/photos")
@Tag(name = "Photos", description = "Fotos de las solicitudes (RF3.1, RF3.2)")
public class PhotoController {

    private final PhotoService photoService;
    private final CurrentActorProvider actorProvider;

    public PhotoController(PhotoService photoService, CurrentActorProvider actorProvider) {
        this.photoService = photoService;
        this.actorProvider = actorProvider;
    }

    @PostMapping
    @Operation(summary = "Agregar una foto",
            description = "RF3.1, RF3.2. Solo el cliente dueño, con la solicitud PENDING u OPEN. Máximo 3 en una urgencia "
                    + "y 5 en una programada (409 PHOTO_LIMIT). fileUrl es la dirección https del archivo ya subido.")
    public ResponseEntity<ApiResponse<PhotoResponseDTO>> add(@PathVariable Long requestId,
                                                             @Valid @RequestBody AddPhotoDTO dto) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>(photoService.add(requestId, dto, actorProvider.current())));
    }

    @GetMapping
    @Operation(summary = "Ver las fotos",
            description = "El cliente dueño, el profesional asignado, el administrador y, mientras está abierta, cualquier profesional.")
    public ResponseEntity<ApiResponse<List<PhotoResponseDTO>>> findAll(@PathVariable Long requestId) {
        return ResponseEntity.ok(new ApiResponse<>(photoService.findAll(requestId, actorProvider.current())));
    }

    @DeleteMapping("/{photoId}")
    @Operation(summary = "Quitar una foto", description = "Solo el cliente dueño, con la solicitud PENDING u OPEN.")
    public ResponseEntity<Void> delete(@PathVariable Long requestId, @PathVariable Long photoId) {
        photoService.delete(requestId, photoId, actorProvider.current());
        return ResponseEntity.noContent().build();
    }
}
