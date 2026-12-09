package co.fixgo.request.services.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.fixgo.request.clients.NotificationClient;
import co.fixgo.request.dto.MessageResponseDTO;
import co.fixgo.request.dto.SendMessageDTO;
import co.fixgo.request.exceptions.BusinessRuleException;
import co.fixgo.request.exceptions.ForbiddenOperationException;
import co.fixgo.request.exceptions.InvalidRequestDataException;
import co.fixgo.request.exceptions.ResourceNotFoundException;
import co.fixgo.request.models.Message;
import co.fixgo.request.models.RequestMode;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.repositories.MessageRepository;
import co.fixgo.request.repositories.QuoteRepository;
import co.fixgo.request.repositories.ServiceRequestRepository;
import co.fixgo.request.security.ActorRole;
import co.fixgo.request.security.CurrentActor;
import co.fixgo.request.services.AuditService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * RF5.4: quién escribe en cada conversación, cuándo se cierra el chat y qué se guarda.
 */
class MessageServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-09T15:00:00Z");
    private static final CurrentActor CLIENT = new CurrentActor(55L, ActorRole.CLIENT);
    private static final CurrentActor OTHER_CLIENT = new CurrentActor(56L, ActorRole.CLIENT);
    private static final CurrentActor QUOTING = new CurrentActor(201L, ActorRole.PROVIDER);
    private static final CurrentActor STRANGER = new CurrentActor(299L, ActorRole.PROVIDER);
    private static final CurrentActor ADMIN = new CurrentActor(1L, ActorRole.ADMIN);

    private final ServiceRequestRepository requests = mock(ServiceRequestRepository.class);
    private final QuoteRepository quotes = mock(QuoteRepository.class);
    private final MessageRepository messages = mock(MessageRepository.class);
    private final NotificationClient notificationClient = mock(NotificationClient.class);
    private final AuditService audit = mock(AuditService.class);
    private final MessageServiceImpl service = new MessageServiceImpl(requests, quotes, messages, notificationClient,
            audit, Clock.fixed(NOW, ZoneOffset.UTC));

    private ServiceRequest request;

    @BeforeEach
    void setUp() {
        request = new ServiceRequest();
        request.setId(10L);
        request.setClientId(55L);
        request.setMode(RequestMode.SCHEDULED);
        request.setStatus(RequestStatus.OPEN);
        when(requests.findById(10L)).thenReturn(Optional.of(request));
        when(quotes.existsByRequestIdAndProviderId(10L, 201L)).thenReturn(true);
        when(messages.save(any(Message.class))).thenAnswer(inv -> {
            Message m = inv.getArgument(0);
            m.setId(1L);
            return m;
        });
    }

    @Test
    void theClientWritesToAProviderWhoQuoted() {
        MessageResponseDTO sent = service.send(10L, new SendMessageDTO(201L, "  ¿Puede el sábado?  ", null), CLIENT);

        assertThat(sent.providerId()).isEqualTo(201L);
        assertThat(sent.senderRole()).isEqualTo(ActorRole.CLIENT);
        assertThat(sent.body()).isEqualTo("¿Puede el sábado?");
        assertThat(sent.sentAt()).isEqualTo(NOW);
        verify(notificationClient).notifyMessage(any(ServiceRequest.class), any(Message.class));
        verify(audit).record(CLIENT, "MESSAGE_SENT", "messages", 10L, "conversación con el profesional 201");
    }

    @Test
    void theProviderWritesInItsOwnConversationWithAPhoto() {
        MessageResponseDTO sent = service.send(10L, new SendMessageDTO(999L, null, "https://cdn.fixgo.co/f.jpg"), QUOTING);

        assertThat(sent.providerId()).isEqualTo(201L);
        assertThat(sent.photoUrl()).isEqualTo("https://cdn.fixgo.co/f.jpg");
        assertThat(sent.body()).isNull();
    }

    @Test
    void theAssignedProviderCanWriteWithoutAQuote() {
        request.setProviderId(299L);
        request.setStatus(RequestStatus.ON_THE_WAY);

        assertThat(service.send(10L, new SendMessageDTO(null, "Voy en camino", null), STRANGER).providerId())
                .isEqualTo(299L);
    }

    @Test
    void aMessageNeedsTextOrPhoto() {
        assertThatThrownBy(() -> service.send(10L, new SendMessageDTO(201L, "   ", null), CLIENT))
                .isInstanceOf(InvalidRequestDataException.class);
        verify(messages, never()).save(any());
    }

    @Test
    void theChatClosesWhenTheRequestEnds() {
        for (RequestStatus closed : MessageServiceImpl.CLOSED) {
            request.setStatus(closed);
            assertThatThrownBy(() -> service.send(10L, new SendMessageDTO(201L, "Hola", null), CLIENT))
                    .isInstanceOfSatisfying(BusinessRuleException.class,
                            e -> assertThat(e.getCode()).isEqualTo("CHAT_CLOSED"));
        }
    }

    @Test
    void onlyParticipantsWrite() {
        assertThatThrownBy(() -> service.send(10L, new SendMessageDTO(201L, "Hola", null), OTHER_CLIENT))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.send(10L, new SendMessageDTO(null, "Hola", null), STRANGER))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.send(10L, new SendMessageDTO(201L, "Hola", null), ADMIN))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.send(10L, new SendMessageDTO(null, "Hola", null), CLIENT))
                .isInstanceOf(InvalidRequestDataException.class);
        assertThatThrownBy(() -> service.send(10L, new SendMessageDTO(298L, "Hola", null), CLIENT))
                .isInstanceOf(InvalidRequestDataException.class);
    }

    @Test
    void readingAConversation() {
        Message m = new Message(10L, 201L, 55L, ActorRole.CLIENT, "Hola", null, NOW);
        when(messages.findByRequestIdAndProviderIdOrderBySentAtAscIdAsc(10L, 201L)).thenReturn(List.of(m));
        request.setStatus(RequestStatus.CANCELLED); // se puede leer aunque esté cerrado

        assertThat(service.findConversation(10L, 201L, CLIENT)).extracting(MessageResponseDTO::body).containsExactly("Hola");
        assertThat(service.findConversation(10L, null, QUOTING)).hasSize(1);
        assertThat(service.findConversation(10L, 201L, ADMIN)).hasSize(1);
        assertThatThrownBy(() -> service.findConversation(10L, null, ADMIN)).isInstanceOf(InvalidRequestDataException.class);
        assertThatThrownBy(() -> service.findConversation(10L, null, new CurrentActor(9L, ActorRole.SERVICE)))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void aMissingRequestIsNotFound() {
        when(requests.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findConversation(99L, 201L, CLIENT)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void theSavedMessageKeepsTheSender() {
        service.send(10L, new SendMessageDTO(201L, "Hola", null), CLIENT);

        ArgumentCaptor<Message> captor = ArgumentCaptor.forClass(Message.class);
        verify(messages).save(captor.capture());
        assertThat(captor.getValue().getSenderId()).isEqualTo(55L);
        assertThat(captor.getValue().getRequestId()).isEqualTo(10L);
    }
}
