package co.fixgo.request.services.impl;

import co.fixgo.request.models.RequestDeadline;
import co.fixgo.request.models.RequestMode;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.models.StatusChange;
import co.fixgo.request.repositories.RequestDeadlineRepository;
import co.fixgo.request.repositories.StatusChangeRepository;
import co.fixgo.request.security.CurrentActor;
import co.fixgo.request.services.AuditService;
import co.fixgo.request.services.RequestJournal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lo que ocurre en cada cambio de estado, dentro de la misma transacción del cambio (si se deshace, esto también):
 * <ul>
 *   <li>RF4.5, RN-08: una fila en el historial.</li>
 *   <li>RF3.9: al entrar una programada en OPEN (al crearla o convertirla) se programa su vencimiento; al salir
 *       de OPEN se cancela.</li>
 *   <li>BD-06: un registro de auditoría.</li>
 * </ul>
 */
@Service
public class RequestJournalImpl implements RequestJournal {

    /** Tamaño de la columna reason (V5). */
    static final int MAX_REASON = 500;
    static final String MODULE = "requests";

    private final StatusChangeRepository history;
    private final RequestDeadlineRepository deadlines;
    private final AuditService audit;
    private final Duration scheduledExpiry;
    private final Clock clock;

    public RequestJournalImpl(StatusChangeRepository history, RequestDeadlineRepository deadlines, AuditService audit,
                              @Value("${fixgo.deadlines.scheduled-expiry:7d}") Duration scheduledExpiry, Clock clock) {
        this.history = history;
        this.deadlines = deadlines;
        this.audit = audit;
        this.scheduledExpiry = scheduledExpiry;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void statusChanged(ServiceRequest request, RequestStatus from, CurrentActor actor, String reason) {
        Instant now = Instant.now(clock).truncatedTo(ChronoUnit.SECONDS);
        String cleanReason = reason == null || reason.isBlank() ? null : reason.trim();
        if (cleanReason != null && cleanReason.length() > MAX_REASON) {
            cleanReason = cleanReason.substring(0, MAX_REASON);
        }
        history.save(new StatusChange(request.getId(), from, request.getStatus(), actor.userId(), actor.role(),
                cleanReason, now));
        scheduleOrCancelExpiry(request, from, now);
        audit.record(actor, from == null ? "REQUEST_CREATED" : "STATUS_" + request.getStatus(), MODULE,
                request.getId(), (from == null ? "" : from + " -> ") + request.getStatus());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void activity(Long requestId, CurrentActor actor, String action, String module) {
        audit.record(actor, action, module, requestId, null);
    }

    private void scheduleOrCancelExpiry(ServiceRequest request, RequestStatus from, Instant now) {
        boolean entersOpen = request.getStatus() == RequestStatus.OPEN && from != RequestStatus.OPEN;
        if (entersOpen && request.getMode() == RequestMode.SCHEDULED
                && !deadlines.existsByRequestIdAndTypeAndCycle(request.getId(), RequestDeadline.Type.SCHEDULED_EXPIRY, 1)) {
            deadlines.save(new RequestDeadline(request.getId(), RequestDeadline.Type.SCHEDULED_EXPIRY,
                    now.plus(scheduledExpiry)));
        }
        if (from == RequestStatus.OPEN && request.getStatus() != RequestStatus.OPEN) {
            deadlines.cancelPending(request.getId(), RequestDeadline.Type.SCHEDULED_EXPIRY);
        }
    }
}
