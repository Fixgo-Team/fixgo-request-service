package co.fixgo.request.services.impl;

import co.fixgo.request.clients.NotificationClient;
import co.fixgo.request.models.QuoteStatus;
import co.fixgo.request.models.RequestDeadline;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.repositories.QuoteRepository;
import co.fixgo.request.repositories.RequestDeadlineRepository;
import co.fixgo.request.repositories.ServiceRequestRepository;
import co.fixgo.request.security.ActorRole;
import co.fixgo.request.security.CurrentActor;
import co.fixgo.request.services.DeadlineService;
import co.fixgo.request.services.RequestJournal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RF3.9: una solicitud programada sin cotización aceptada se cierra como EXPIRED 7 días después de crearse o
 * convertirse. Sus cotizaciones abiertas quedan EXPIRED y se avisa al cliente.
 */
@Service
public class DeadlineServiceImpl implements DeadlineService {

    /** Los plazos los cumple el sistema, no una persona. */
    static final CurrentActor SYSTEM = new CurrentActor(null, ActorRole.SERVICE);
    static final String EXPIRY_REASON = "Sin cotización aceptada en el plazo (RF3.9).";

    private static final Logger log = LoggerFactory.getLogger(DeadlineServiceImpl.class);

    private final RequestDeadlineRepository deadlines;
    private final ServiceRequestRepository requests;
    private final QuoteRepository quotes;
    private final RequestJournal journal;
    private final NotificationClient notificationClient;
    private final Clock clock;

    public DeadlineServiceImpl(RequestDeadlineRepository deadlines, ServiceRequestRepository requests,
                               QuoteRepository quotes, RequestJournal journal, NotificationClient notificationClient,
                               Clock clock) {
        this.deadlines = deadlines;
        this.requests = requests;
        this.quotes = quotes;
        this.journal = journal;
        this.notificationClient = notificationClient;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Long> findDueDeadlineIds() {
        return deadlines.findDueIds(Instant.now(clock));
    }

    @Override
    @Transactional
    public void process(Long deadlineId) {
        Optional<RequestDeadline> locked = deadlines.lockForProcessing(deadlineId);
        if (locked.isEmpty() || !locked.get().isPending()) {
            return;
        }
        RequestDeadline deadline = locked.get();
        ServiceRequest request = requests.findById(deadline.getRequestId()).orElse(null);
        if (deadline.getType() != RequestDeadline.Type.SCHEDULED_EXPIRY || request == null
                || request.getStatus() != RequestStatus.OPEN) {
            // Ya no aplica (por ejemplo, se aceptó una cotización justo antes)
            deadline.cancel();
            deadlines.saveAndFlush(deadline);
            return;
        }
        // Primero se marca el plazo; el diario luego cancela los pendientes de la solicitud y este ya no lo está
        deadline.fire();
        deadlines.saveAndFlush(deadline);

        request.setStatus(RequestStatus.EXPIRED);
        ServiceRequest saved = requests.save(request);
        quotes.changeStatus(saved.getId(), QuoteStatus.OPEN, QuoteStatus.EXPIRED, null);
        journal.statusChanged(saved, RequestStatus.OPEN, SYSTEM, EXPIRY_REASON);
        notificationClient.notifyStatusChanged(saved);
        log.info("Solicitud {} vencida sin cotización aceptada", saved.getId());
    }

    @Override
    @Transactional
    public int expireOverdueQuotes() {
        return quotes.expireOverdue(Instant.now(clock));
    }
}
