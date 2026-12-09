package co.fixgo.request.services.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.fixgo.request.models.RequestDeadline;
import co.fixgo.request.models.RequestMode;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.models.StatusChange;
import co.fixgo.request.repositories.RequestDeadlineRepository;
import co.fixgo.request.repositories.StatusChangeRepository;
import co.fixgo.request.security.ActorRole;
import co.fixgo.request.security.CurrentActor;
import co.fixgo.request.services.AuditService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Cada cambio de estado deja una fila en el historial (RF4.5, RN-08) y programa o cancela el vencimiento (RF3.9).
 */
class RequestJournalImplTest {

    private static final Instant NOW = Instant.parse("2026-12-09T15:00:00.700Z");
    private static final Instant NOW_SECONDS = Instant.parse("2026-12-09T15:00:00Z");
    private static final CurrentActor CLIENT = new CurrentActor(55L, ActorRole.CLIENT);

    private final StatusChangeRepository history = mock(StatusChangeRepository.class);
    private final RequestDeadlineRepository deadlines = mock(RequestDeadlineRepository.class);
    private final AuditService audit = mock(AuditService.class);
    private final RequestJournalImpl journal = new RequestJournalImpl(history, deadlines, audit, Duration.ofDays(7),
            Clock.fixed(NOW, ZoneOffset.UTC));

    private StatusChange saved() {
        ArgumentCaptor<StatusChange> captor = ArgumentCaptor.forClass(StatusChange.class);
        verify(history).save(captor.capture());
        return captor.getValue();
    }

    private ServiceRequest request(RequestMode mode, RequestStatus status) {
        ServiceRequest request = new ServiceRequest();
        request.setId(10L);
        request.setMode(mode);
        request.setStatus(status);
        return request;
    }

    @Test
    void recordsWhoChangedTheStatusAndWhen() {
        journal.statusChanged(request(RequestMode.URGENT, RequestStatus.ACCEPTED), RequestStatus.PENDING,
                new CurrentActor(9L, ActorRole.SERVICE), null);

        StatusChange change = saved();
        assertThat(change.getRequestId()).isEqualTo(10L);
        assertThat(change.getFromStatus()).isEqualTo(RequestStatus.PENDING);
        assertThat(change.getToStatus()).isEqualTo(RequestStatus.ACCEPTED);
        assertThat(change.getChangedBy()).isEqualTo(9L);
        assertThat(change.getChangedByRole()).isEqualTo(ActorRole.SERVICE);
        assertThat(change.getReason()).isNull();
        assertThat(change.getCycle()).isEqualTo(1);
        assertThat(change.getChangedAt()).isEqualTo(NOW_SECONDS);
    }

    @Test
    void theReasonIsTrimmedAndFitsTheColumn() {
        journal.statusChanged(request(RequestMode.SCHEDULED, RequestStatus.CANCELLED), RequestStatus.OPEN, CLIENT,
                "  " + "x".repeat(600) + "  ");

        assertThat(saved().getReason()).hasSize(RequestJournalImpl.MAX_REASON);
    }

    @Test
    void aBlankReasonIsStoredAsNull() {
        journal.statusChanged(request(RequestMode.URGENT, RequestStatus.PENDING), null, CLIENT, "   ");

        StatusChange change = saved();
        assertThat(change.getReason()).isNull();
        assertThat(change.getFromStatus()).isNull();
        verify(deadlines, never()).save(any());
    }

    @Test
    void aScheduledRequestThatOpensGetsItsExpiryInSevenDays() {
        journal.statusChanged(request(RequestMode.SCHEDULED, RequestStatus.OPEN), null, CLIENT, null);

        ArgumentCaptor<RequestDeadline> captor = ArgumentCaptor.forClass(RequestDeadline.class);
        verify(deadlines).save(captor.capture());
        assertThat(captor.getValue().getType()).isEqualTo(RequestDeadline.Type.SCHEDULED_EXPIRY);
        assertThat(captor.getValue().getDueAt()).isEqualTo(NOW_SECONDS.plus(Duration.ofDays(7)));
        assertThat(captor.getValue().isPending()).isTrue();
    }

    @Test
    void aConvertedUrgencyAlsoGetsItsExpiryButOnlyOnce() {
        when(deadlines.existsByRequestIdAndTypeAndCycle(10L, RequestDeadline.Type.SCHEDULED_EXPIRY, 1))
                .thenReturn(false, true);

        journal.statusChanged(request(RequestMode.SCHEDULED, RequestStatus.OPEN), RequestStatus.PENDING, CLIENT, null);
        journal.statusChanged(request(RequestMode.SCHEDULED, RequestStatus.OPEN), RequestStatus.PENDING, CLIENT, null);

        verify(deadlines).save(any(RequestDeadline.class));
    }

    @Test
    void leavingOpenCancelsTheExpiry() {
        journal.statusChanged(request(RequestMode.SCHEDULED, RequestStatus.ACCEPTED), RequestStatus.OPEN, CLIENT, null);

        verify(deadlines).cancelPending(10L, RequestDeadline.Type.SCHEDULED_EXPIRY);
        verify(deadlines, never()).save(any());
    }

    @Test
    void everyChangeAndActivityIsAudited() {
        journal.statusChanged(request(RequestMode.URGENT, RequestStatus.PENDING), null, CLIENT, null);
        journal.statusChanged(request(RequestMode.URGENT, RequestStatus.CANCELLED), RequestStatus.PENDING, CLIENT, "Motivo");
        journal.activity(10L, CLIENT, "REQUEST_UPDATED", "requests");

        verify(audit).record(CLIENT, "REQUEST_CREATED", "requests", 10L, "PENDING");
        verify(audit).record(CLIENT, "STATUS_CANCELLED", "requests", 10L, "PENDING -> CANCELLED");
        verify(audit).record(CLIENT, "REQUEST_UPDATED", "requests", 10L, null);
    }
}
