package co.fixgo.request.dto;

import co.fixgo.request.models.RequestPhoto;
import java.time.Instant;

/**
 * Foto de una solicitud.
 */
public record PhotoResponseDTO(Long id, String fileUrl, int position, Instant createdAt) {

    public static PhotoResponseDTO from(RequestPhoto photo) {
        return new PhotoResponseDTO(photo.getId(), photo.getFileUrl(), photo.getPosition(), photo.getCreatedAt());
    }
}
