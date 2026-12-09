package co.fixgo.request.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Mensaje nuevo (RF5.4): texto, foto o ambos.
 *
 * @param providerId profesional de la conversación; obligatorio si escribe el cliente, se ignora si escribe el
 *                   profesional (es él mismo)
 * @param body       texto del mensaje
 * @param photoUrl   dirección https de la foto ya subida al almacenamiento de archivos (ADR-007)
 */
public record SendMessageDTO(
        @Positive(message = "El profesional no es válido.")
        Long providerId,

        @Size(max = 2000, message = "El mensaje admite máximo 2000 caracteres.")
        String body,

        @Size(max = 500, message = "La dirección de la foto admite máximo 500 caracteres.")
        @Pattern(regexp = "^https://\\S+$", message = "La foto debe ser una dirección https.")
        String photoUrl) {
}
