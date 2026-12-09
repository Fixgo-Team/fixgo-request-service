package co.fixgo.request.dto;

import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.StatusChange;
import co.fixgo.request.security.ActorRole;
import java.time.Instant;

/**
 * Un paso del historial de una solicitud (RF4.6). fromStatus es null en la creación.
 */
public record StatusChangeDTO(RequestStatus fromStatus, RequestStatus toStatus, Long changedBy,
                              ActorRole changedByRole, String reason, Instant changedAt) {

    public static StatusChangeDTO from(StatusChange change) {
        return new StatusChangeDTO(change.getFromStatus(), change.getToStatus(), change.getChangedBy(),
                change.getChangedByRole(), change.getReason(), change.getChangedAt());
    }
}
