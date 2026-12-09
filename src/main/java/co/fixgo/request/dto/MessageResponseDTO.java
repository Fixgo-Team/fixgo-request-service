package co.fixgo.request.dto;

import co.fixgo.request.models.Message;
import co.fixgo.request.security.ActorRole;
import java.time.Instant;

/**
 * Mensaje de una conversación (RF5.4).
 */
public record MessageResponseDTO(Long id, Long requestId, Long providerId, Long senderId, ActorRole senderRole,
                                 String body, String photoUrl, Instant sentAt) {

    public static MessageResponseDTO from(Message m) {
        return new MessageResponseDTO(m.getId(), m.getRequestId(), m.getProviderId(), m.getSenderId(), m.getSenderRole(),
                m.getBody(), m.getPhotoUrl(), m.getSentAt());
    }
}
