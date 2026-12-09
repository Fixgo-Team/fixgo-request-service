package co.fixgo.request.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Foto nueva de una solicitud: la dirección https del archivo ya subido al almacenamiento (ADR-007).
 */
public record AddPhotoDTO(
        @NotBlank(message = "La dirección de la foto es obligatoria.")
        @Size(max = 500, message = "La dirección de la foto admite máximo 500 caracteres.")
        @Pattern(regexp = "^https://\\S+$", message = "La foto debe ser una dirección https.")
        String fileUrl) {
}
