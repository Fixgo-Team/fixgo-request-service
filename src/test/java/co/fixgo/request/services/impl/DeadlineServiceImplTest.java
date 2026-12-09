package co.fixgo.request.services.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.fixgo.request.clients.NotificationClient;
import co.fixgo.request.models.QuoteStatus;
import co.fixgo.request.models.RequestDeadline;
import co.fixgo.request.models.RequestMode;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.repositories.QuoteRepository;
import co.fixgo.request.repositories.RequestDeadlineRepository;
import co.fixgo.request.repositories.ServiceRequestRepository;
import co.fixgo.request.services.RequestJournal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * RF3.9: una programada sin cotización aceptada vence; si ya no está OPEN, el plazo se cancela.
 */
class DeadlineServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-16T15:00:00Z");

    private final RequestDeadlineRepository deadlines = mock(RequestDeadlineRepository.class);
    private final ServiceRequestRepository requests = mock(ServiceRequestRepository.class);
    private final QuoteRepository quotes = mock(QuoteRepository.class);
    private final RequestJournal journal = mock(RequestJournal.class);
    private final NotificationClient notificationClient = mock(NotificationClient.class);
    private final DeadlineServiceImpl service = new DeadlineServiceImpl(deadlines, requests, quotes, journal,
            notificationClient, Clock.fixed(NOW, ZoneOffset.UTC));

    private RequestDeadline deadline;
    private ServiceRequest request;

    @BeforeEach
    void setUp() {
        deadline = new RequestDeadline(10L, RequestDeadline.Type.SCHEDULED_EXPIRY, NOW.minusSeconds(1));
        deadline.setId(1L);
        request = new ServiceRequest();
        request.setId(10L);
        request.setMode(RequestMode.SCHEDULED);
        request.setStatus(RequestStatus.OPEN);
        when(deadlines.lockForProcessing(1L)).thenReturn(Optional.of(deadline));
        when(requests.findById(10L)).thenReturn(Optional.of(request));
        when(requests.save(any(ServiceRequest.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void findsTheDueDeadlinesAtThisMoment() {
        when(deadlines.findDueIds(NOW)).thenReturn(List.of(1L, 2L));

        assertThat(service.findDueDeadlineIds()).containsExactly(1L, 2L);
    }

    @Test
    void anOpenScheduledRequestExpires() {
        service.process(1L);

        assertThat(request.getStatus()).isEqualTo(RequestStatus.EXPIRED);
        assertThat(deadline.getStatus()).isEqualTo(RequestDeadline.Status.FIRED);
        verify(quotes).changeStatus(10L, QuoteStatus.OPEN, QuoteStatus.EXPIRED, null);
        verify(journal).statusChanged(request, RequestStatus.OPEN, DeadlineServiceImpl.SYSTEM,
                DeadlineServiceImpl.EXPIRY_REASON);
        verify(notificationClient).notifyStatusChanged(request);
    }

    @Test
    void aRequestThatIsNoLongerOpenOnlyCancelsTheDeadline() {
        request.setStatus(RequestStatus.ACCEPTED);

        service.process(1L);

        assertThat(deadline.getStatus()).isEqualTo(RequestDeadline.Status.CANCELLED);
        assertThat(request.getStatus()).isEqualTo(RequestStatus.ACCEPTED);
        verifyNoInteractions(journal, notificationClient, quotes);
    }

    @Test
    void aDeadlineLockedByAnotherInstanceOrAlreadyDoneIsSkipped() {
        when(deadlines.lockForProcessing(2L)).thenReturn(Optional.empty());
        RequestDeadline done = new RequestDeadline(10L, RequestDeadline.Type.SCHEDULED_EXPIRY, NOW);
        done.fire();
        when(deadlines.lockForProcessing(3L)).thenReturn(Optional.of(done));

        service.process(2L);
        service.process(3L);

        verify(requests, never()).findById(any());
        verifyNoInteractions(journal);
    }

    @Test
    void overdueQuotesExpire() {
        when(quotes.expireOverdue(NOW)).thenReturn(3);

        assertThat(service.expireOverdueQuotes()).isEqualTo(3);
    }
}
