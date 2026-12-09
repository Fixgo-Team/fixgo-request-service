package co.fixgo.request.services.impl;

import co.fixgo.request.clients.NotificationClient;
import co.fixgo.request.dto.MessageResponseDTO;
import co.fixgo.request.dto.SendMessageDTO;
import co.fixgo.request.exceptions.BusinessRuleException;
import co.fixgo.request.exceptions.ForbiddenOperationException;
import co.fixgo.request.exceptions.InvalidRequestDataException;
import co.fixgo.request.exceptions.ResourceNotFoundException;
import co.fixgo.request.models.Message;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.repositories.MessageRepository;
import co.fixgo.request.repositories.QuoteRepository;
import co.fixgo.request.repositories.ServiceRequestRepository;
import co.fixgo.request.security.ActorRole;
import co.fixgo.request.security.CurrentActor;
import co.fixgo.request.services.AuditService;
import co.fixgo.request.services.MessageService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RF5.4: mensajes de texto y foto entre el cliente y cada profesional que cotiza o queda asignado.
 * Cada pareja cliente–profesional tiene su propia conversación. El chat se cierra al completar, cancelar o vencer.
 */
@Service
public class MessageServiceImpl implements MessageService {

    /** Estados en los que el chat ya no admite mensajes (RF5.4). */
    static final Set<RequestStatus> CLOSED = EnumSet.of(RequestStatus.COMPLETED, RequestStatus.CANCELLED,
            RequestStatus.EXPIRED);

    private final ServiceRequestRepository requests;
    private final QuoteRepository quotes;
    private final MessageRepository messages;
    private final NotificationClient notificationClient;
    private final AuditService audit;
    private final Clock clock;

    public MessageServiceImpl(ServiceRequestRepository requests, QuoteRepository quotes, MessageRepository messages,
                              NotificationClient notificationClient, AuditService audit, Clock clock) {
        this.requests = requests;
        this.quotes = quotes;
        this.messages = messages;
        this.notificationClient = notificationClient;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    @Transactional
    public MessageResponseDTO send(Long requestId, SendMessageDTO dto, CurrentActor actor) {
        if (!actor.is(ActorRole.CLIENT) && !actor.is(ActorRole.PROVIDER)) {
            throw new ForbiddenOperationException("Solo el cliente y el profesional escriben en el chat.");
        }
        ServiceRequest request = getOrThrow(requestId);
        Long providerId = conversationOf(request, dto.providerId(), actor);
        if (CLOSED.contains(request.getStatus())) {
            throw new BusinessRuleException("CHAT_CLOSED",
                    "El chat se cerró porque la solicitud está " + request.getStatus().label() + ".");
        }
        String body = dto.body() == null || dto.body().isBlank() ? null : dto.body().trim();
        String photoUrl = dto.photoUrl() == null || dto.photoUrl().isBlank() ? null : dto.photoUrl().trim();
        if (body == null && photoUrl == null) {
            throw new InvalidRequestDataException("body", "Escribe un mensaje o adjunta una foto.");
        }
        Message saved = messages.save(new Message(requestId, providerId, actor.userId(), actor.role(), body, photoUrl,
                Instant.now(clock).truncatedTo(ChronoUnit.SECONDS)));
        audit.record(actor, "MESSAGE_SENT", "messages", requestId, "conversación con el profesional " + providerId);
        notificationClient.notifyMessage(request, saved);
        return MessageResponseDTO.from(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MessageResponseDTO> findConversation(Long requestId, Long providerId, CurrentActor actor) {
        ServiceRequest request = getOrThrow(requestId);
        Long conversation = actor.is(ActorRole.ADMIN) ? requireProvider(providerId)
                : conversationOf(request, providerId, actor);
        return messages.findByRequestIdAndProviderIdOrderBySentAtAscIdAsc(requestId, conversation).stream()
                .map(MessageResponseDTO::from).toList();
    }

    /**
     * Profesional de la conversación, comprobando que quien llama participa en ella: el cliente dueño con un
     * profesional que cotizó o está asignado, o ese mismo profesional.
     */
    private Long conversationOf(ServiceRequest request, Long providerId, CurrentActor actor) {
        Long provider = switch (actor.role()) {
            case CLIENT -> {
                if (!request.getClientId().equals(actor.userId())) {
                    throw new ForbiddenOperationException("La solicitud no te pertenece.");
                }
                yield requireProvider(providerId);
            }
            case PROVIDER -> actor.userId();
            default -> throw new ForbiddenOperationException("No tienes permiso para ver este chat.");
        };
        boolean assigned = provider.equals(request.getProviderId());
        if (!assigned && !quotes.existsByRequestIdAndProviderId(request.getId(), provider)) {
            throw actor.is(ActorRole.PROVIDER)
                    ? new ForbiddenOperationException("Solo escriben los profesionales que cotizaron o están asignados.")
                    : new InvalidRequestDataException("providerId", "Ese profesional no cotizó ni está asignado.");
        }
        return provider;
    }

    private static Long requireProvider(Long providerId) {
        if (providerId == null) {
            throw new InvalidRequestDataException("providerId", "Indica el profesional de la conversación.");
        }
        return providerId;
    }

    private ServiceRequest getOrThrow(Long id) {
        return requests.findById(id).orElseThrow(() -> new ResourceNotFoundException("La solicitud " + id + " no existe."));
    }
}
