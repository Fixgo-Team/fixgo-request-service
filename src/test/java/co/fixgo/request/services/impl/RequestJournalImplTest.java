package co.fixgo.request.services.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.models.StatusChange;
import co.fixgo.request.repositories.StatusChangeRepository;
import co.fixgo.request.security.ActorRole;
import co.fixgo.request.security.CurrentActor;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Cada cambio de estado deja una fila con quién lo hizo, cuándo y el motivo (RF4.5, RN-08).
 */
class RequestJournalImplTest {

    private static final Instant NOW = Instant.parse("2026-12-09T15:00:00.700Z");

    private final StatusChangeRepository history = mock(StatusChangeRepository.class);
    private final RequestJournalImpl journal = new RequestJournalImpl(history, Clock.fixed(NOW, ZoneOffset.UTC));

    private StatusChange saved() {
        ArgumentCaptor<StatusChange> captor = ArgumentCaptor.forClass(StatusChange.class);
        verify(history).save(captor.capture());
        return captor.getValue();
    }

    private ServiceRequest request(RequestStatus status) {
        ServiceRequest request = new ServiceRequest();
        request.setId(10L);
        request.setStatus(status);
        return request;
    }

    @Test
    void recordsWhoChangedTheStatusAndWhen() {
        journal.statusChanged(request(RequestStatus.ACCEPTED), RequestStatus.PENDING,
                new CurrentActor(9L, ActorRole.SERVICE), null);

        StatusChange change = saved();
        assertThat(change.getRequestId()).isEqualTo(10L);
        assertThat(change.getFromStatus()).isEqualTo(RequestStatus.PENDING);
        assertThat(change.getToStatus()).isEqualTo(RequestStatus.ACCEPTED);
        assertThat(change.getChangedBy()).isEqualTo(9L);
        assertThat(change.getChangedByRole()).isEqualTo(ActorRole.SERVICE);
        assertThat(change.getReason()).isNull();
        assertThat(change.getCycle()).isEqualTo(1);
        assertThat(change.getChangedAt()).isEqualTo(Instant.parse("2026-12-09T15:00:00Z"));
    }

    @Test
    void theReasonIsTrimmedAndFitsTheColumn() {
        journal.statusChanged(request(RequestStatus.CANCELLED), RequestStatus.OPEN,
                new CurrentActor(55L, ActorRole.CLIENT), "  " + "x".repeat(600) + "  ");

        assertThat(saved().getReason()).hasSize(RequestJournalImpl.MAX_REASON);
    }

    @Test
    void aBlankReasonIsStoredAsNull() {
        journal.statusChanged(request(RequestStatus.PENDING), null, new CurrentActor(55L, ActorRole.CLIENT), "   ");

        StatusChange change = saved();
        assertThat(change.getReason()).isNull();
        assertThat(change.getFromStatus()).isNull();
    }
}
