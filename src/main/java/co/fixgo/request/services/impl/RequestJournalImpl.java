package co.fixgo.request.services.impl;

import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.models.StatusChange;
import co.fixgo.request.repositories.StatusChangeRepository;
import co.fixgo.request.security.CurrentActor;
import co.fixgo.request.services.RequestJournal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registra cada cambio de estado en el historial (RF4.5, RN-08), dentro de la misma transacción del cambio:
 * si el cambio se deshace, su fila del historial también.
 */
@Service
public class RequestJournalImpl implements RequestJournal {

    /** Tamaño de la columna reason (V5). */
    static final int MAX_REASON = 500;

    private final StatusChangeRepository history;
    private final Clock clock;

    public RequestJournalImpl(StatusChangeRepository history, Clock clock) {
        this.history = history;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void statusChanged(ServiceRequest request, RequestStatus from, CurrentActor actor, String reason) {
        String cleanReason = reason == null || reason.isBlank() ? null : reason.trim();
        if (cleanReason != null && cleanReason.length() > MAX_REASON) {
            cleanReason = cleanReason.substring(0, MAX_REASON);
        }
        history.save(new StatusChange(request.getId(), from, request.getStatus(), actor.userId(), actor.role(),
                cleanReason, Instant.now(clock).truncatedTo(ChronoUnit.SECONDS)));
    }
}
