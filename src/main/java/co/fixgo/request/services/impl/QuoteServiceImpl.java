package co.fixgo.request.services.impl;

import co.fixgo.request.clients.NotificationClient;
import co.fixgo.request.dto.CreateQuoteDTO;
import co.fixgo.request.dto.QuoteResponseDTO;
import co.fixgo.request.dto.RequestResponseDTO;
import co.fixgo.request.exceptions.BusinessRuleException;
import co.fixgo.request.exceptions.ForbiddenOperationException;
import co.fixgo.request.exceptions.InvalidRequestDataException;
import co.fixgo.request.exceptions.ResourceNotFoundException;
import co.fixgo.request.mappers.QuoteMapper;
import co.fixgo.request.mappers.RequestMapper;
import co.fixgo.request.models.Quote;
import co.fixgo.request.models.QuoteStatus;
import co.fixgo.request.models.RequestDateSlot;
import co.fixgo.request.models.RequestMode;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.policies.RequestTransitionPolicy;
import co.fixgo.request.repositories.QuoteRepository;
import co.fixgo.request.repositories.RequestDateSlotRepository;
import co.fixgo.request.repositories.ServiceRequestRepository;
import co.fixgo.request.security.ActorRole;
import co.fixgo.request.security.CurrentActor;
import co.fixgo.request.services.RequestJournal;
import co.fixgo.request.services.QuoteService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reglas de las cotizaciones (RF3.7, RF3.8, RN-04). La base de datos respalda las dos reglas de unicidad
 * (uq_quotes_request_provider y uq_quotes_accepted_request, BD-05): si dos peticiones compiten, una recibe 409.
 */
@Service
public class QuoteServiceImpl implements QuoteService {

    /** RF3.7: una cotización vale como máximo 7 días. */
    static final Duration MAX_VALIDITY = Duration.ofDays(7);

    private final ServiceRequestRepository requestRepository;
    private final RequestDateSlotRepository slotRepository;
    private final QuoteRepository quoteRepository;
    private final QuoteMapper quoteMapper;
    private final RequestMapper requestMapper;
    private final NotificationClient notificationClient;
    private final RequestTransitionPolicy transitionPolicy;
    private final RequestJournal journal;
    private final Clock clock;

    public QuoteServiceImpl(ServiceRequestRepository requestRepository,
                            RequestDateSlotRepository slotRepository,
                            QuoteRepository quoteRepository,
                            QuoteMapper quoteMapper,
                            RequestMapper requestMapper,
                            NotificationClient notificationClient,
                            RequestTransitionPolicy transitionPolicy,
                            RequestJournal journal,
                            Clock clock) {
        this.requestRepository = requestRepository;
        this.slotRepository = slotRepository;
        this.quoteRepository = quoteRepository;
        this.quoteMapper = quoteMapper;
        this.requestMapper = requestMapper;
        this.notificationClient = notificationClient;
        this.transitionPolicy = transitionPolicy;
        this.journal = journal;
        this.clock = clock;
    }

    @Override
    @Transactional
    public QuoteResponseDTO create(Long requestId, CreateQuoteDTO dto, CurrentActor actor) {
        if (!actor.is(ActorRole.PROVIDER)) {
            throw new ForbiddenOperationException("Solo un profesional puede enviar una cotización.");
        }
        ServiceRequest request = getRequest(requestId);
        if (request.getMode() != RequestMode.SCHEDULED || request.getStatus() != RequestStatus.OPEN) {
            throw new BusinessRuleException("REQUEST_NOT_QUOTABLE",
                    "Solo se cotiza una solicitud programada que esté abierta.");
        }
        // RF3.7: una cotización por profesional y solicitud (la base de datos también lo garantiza)
        if (quoteRepository.existsByRequestIdAndProviderId(requestId, actor.userId())) {
            throw new BusinessRuleException("QUOTE_ALREADY_SENT", "Ya enviaste una cotización para esta solicitud.");
        }
        RequestDateSlot slot = slotRepository.findById(dto.getDateSlotId())
                .filter(found -> found.getRequestId().equals(requestId))
                .orElseThrow(() -> new InvalidRequestDataException("dateSlotId",
                        "La franja no pertenece a esta solicitud."));
        // RF3.7: la fecha propuesta cae dentro de una de las franjas del cliente
        if (!slot.contains(dto.getProposedDate())) {
            throw new InvalidRequestDataException("proposedDate",
                    "La fecha propuesta debe estar dentro de la franja elegida.");
        }
        Instant now = Instant.now(clock);
        if (!dto.getValidUntil().isAfter(now) || dto.getValidUntil().isAfter(now.plus(MAX_VALIDITY))) {
            throw new InvalidRequestDataException("validUntil",
                    "La validez debe ser futura y de máximo 7 días.");
        }

        Quote saved = quoteRepository.save(quoteMapper.toEntity(requestId, actor.userId(), dto));
        journal.activity(requestId, actor, "QUOTE_CREATED", "quotes");
        notificationClient.notifyQuoteReceived(request, saved);
        return quoteMapper.toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<QuoteResponseDTO> findByRequest(Long requestId, CurrentActor actor) {
        ServiceRequest request = getRequest(requestId);
        List<Quote> quotes = switch (actor.role()) {
            case ADMIN -> quoteRepository.findByRequestIdOrderByCreatedAtAsc(requestId);
            case CLIENT -> {
                requireOwner(request, actor);
                yield quoteRepository.findByRequestIdOrderByCreatedAtAsc(requestId);
            }
            // Un profesional no ve las cotizaciones de la competencia
            case PROVIDER -> quoteRepository.findByRequestIdAndProviderIdOrderByCreatedAtAsc(requestId, actor.userId());
            default -> throw new ForbiddenOperationException("No tienes permiso para consultar cotizaciones.");
        };
        return quotes.stream().map(quoteMapper::toResponse).toList();
    }

    @Override
    @Transactional
    public RequestResponseDTO accept(Long requestId, Long quoteId, CurrentActor actor) {
        ServiceRequest request = getRequest(requestId);
        requireOwner(request, actor);
        transitionPolicy.check(request.getStatus(), RequestStatus.ACCEPTED, actor.role());

        Quote quote = quoteRepository.findByIdAndRequestId(quoteId, requestId)
                .orElseThrow(() -> new ResourceNotFoundException("La cotización " + quoteId + " no existe en esta solicitud."));
        if (quote.getStatus() != QuoteStatus.OPEN) {
            throw new BusinessRuleException("QUOTE_NOT_OPEN", "Esta cotización ya no se puede aceptar.");
        }
        // RF3.8: una cotización vencida no se puede aceptar
        if (quote.isExpiredAt(Instant.now(clock))) {
            quote.setStatus(QuoteStatus.EXPIRED);
            quoteRepository.save(quote);
            throw new BusinessRuleException("QUOTE_EXPIRED", "La cotización venció; pide una nueva al profesional.");
        }

        quote.setStatus(QuoteStatus.ACCEPTED);
        quoteRepository.save(quote);
        // RF3.8: las demás se rechazan (RN-04: solo una aceptada)
        quoteRepository.changeStatus(requestId, QuoteStatus.OPEN, QuoteStatus.REJECTED, quoteId);

        request.setStatus(RequestStatus.ACCEPTED);
        request.setProviderId(quote.getProviderId());
        // RN-09: en una programada el valor acordado es el de la cotización aceptada
        request.setAgreedValue(quote.getPrice());
        ServiceRequest saved = requestRepository.save(request);
        journal.statusChanged(saved, RequestStatus.OPEN, actor, null);
        notificationClient.notifyStatusChanged(saved);
        return requestMapper.toResponse(saved, slotRepository.findByRequestIdOrderByStartsAtAsc(requestId));
    }

    private ServiceRequest getRequest(Long requestId) {
        return requestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("La solicitud " + requestId + " no existe."));
    }

    private void requireOwner(ServiceRequest request, CurrentActor actor) {
        if (!actor.is(ActorRole.CLIENT) || !request.getClientId().equals(actor.userId())) {
            throw new ForbiddenOperationException("La solicitud no te pertenece.");
        }
    }
}
