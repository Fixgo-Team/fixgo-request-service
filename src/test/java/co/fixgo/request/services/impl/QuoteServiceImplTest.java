package co.fixgo.request.services.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Pruebas unitarias de las reglas de las cotizaciones (RF3.7, RF3.8, RN-04), con dobles de las
 * interfaces: sin base de datos ni Spring.
 */
class QuoteServiceImplTest {

    private RequestJournal journal;

    private static final Instant NOW = Instant.parse("2026-11-12T01:30:00Z");

    private static final Long REQUEST_ID = 10L;
    private static final Long SLOT_ID = 20L;
    private static final Long QUOTE_ID = 30L;
    private static final Long CLIENT_ID = 55L;
    private static final Long PROVIDER_ID = 77L;

    private static final CurrentActor CLIENT = new CurrentActor(55L, ActorRole.CLIENT);
    private static final CurrentActor OTHER_CLIENT = new CurrentActor(56L, ActorRole.CLIENT);
    private static final CurrentActor PROVIDER = new CurrentActor(77L, ActorRole.PROVIDER);
    private static final CurrentActor OTHER_PROVIDER = new CurrentActor(78L, ActorRole.PROVIDER);
    private static final CurrentActor ADMIN = new CurrentActor(1L, ActorRole.ADMIN);
    private static final CurrentActor SERVICE = new CurrentActor(9L, ActorRole.SERVICE);

    private final AtomicLong ids = new AtomicLong(100);

    private ServiceRequestRepository requestRepository;
    private RequestDateSlotRepository slotRepository;
    private QuoteRepository quoteRepository;
    private NotificationClient notificationClient;
    private QuoteServiceImpl service;

    @BeforeEach
    void setUp() {
        requestRepository = mock(ServiceRequestRepository.class);
        slotRepository = mock(RequestDateSlotRepository.class);
        quoteRepository = mock(QuoteRepository.class);
        notificationClient = mock(NotificationClient.class);
        journal = mock(RequestJournal.class);
        service = new QuoteServiceImpl(requestRepository, slotRepository, quoteRepository, new QuoteMapper(),
                new RequestMapper(), notificationClient, new RequestTransitionPolicy(), journal,
                Clock.fixed(NOW, ZoneOffset.UTC));

        when(quoteRepository.save(any(Quote.class))).thenAnswer(invocation -> {
            Quote saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(ids.incrementAndGet());
            }
            return saved;
        });
        when(requestRepository.save(any(ServiceRequest.class))).thenAnswer(invocation -> {
            ServiceRequest saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(ids.incrementAndGet());
            }
            return saved;
        });
        when(slotRepository.findByRequestIdOrderByStartsAtAsc(anyLong())).thenReturn(List.of());
    }

    // ---------------------------------------------------------------------------------------------
    // create (RF3.7)
    // ---------------------------------------------------------------------------------------------

    @Test
    void providerCreatesAValidQuote() {
        scheduled(RequestStatus.OPEN);
        slot();

        QuoteResponseDTO result = service.create(REQUEST_ID, validDto(), PROVIDER);

        assertThat(result.getId()).isNotNull();
        assertThat(result.getStatus()).isEqualTo(QuoteStatus.OPEN);
        assertThat(result.getProviderId()).isEqualTo(PROVIDER_ID);
        verify(notificationClient).notifyQuoteReceived(any(ServiceRequest.class), any(Quote.class));
    }

    @Test
    void clientCannotSendAQuote() {
        assertThatThrownBy(() -> service.create(REQUEST_ID, validDto(), CLIENT))
                .isInstanceOf(ForbiddenOperationException.class);
        verify(quoteRepository, never()).save(any(Quote.class));
    }

    @Test
    void urgentRequestIsNotQuotable() {
        ServiceRequest request = scheduled(RequestStatus.OPEN);
        request.setMode(RequestMode.URGENT);

        assertThatThrownBy(() -> service.create(REQUEST_ID, validDto(), PROVIDER))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("REQUEST_NOT_QUOTABLE");
    }

    @Test
    void scheduledRequestThatIsNotOpenIsNotQuotable() {
        scheduled(RequestStatus.ACCEPTED);

        assertThatThrownBy(() -> service.create(REQUEST_ID, validDto(), PROVIDER))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("REQUEST_NOT_QUOTABLE");
    }

    @Test
    void providerCannotQuoteTheSameRequestTwice() {
        scheduled(RequestStatus.OPEN);
        when(quoteRepository.existsByRequestIdAndProviderId(REQUEST_ID, PROVIDER_ID)).thenReturn(true);

        assertThatThrownBy(() -> service.create(REQUEST_ID, validDto(), PROVIDER))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("QUOTE_ALREADY_SENT");
        verify(quoteRepository, never()).save(any(Quote.class));
    }

    @Test
    void unknownDateSlotIsRejected() {
        scheduled(RequestStatus.OPEN);
        when(slotRepository.findById(SLOT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(REQUEST_ID, validDto(), PROVIDER))
                .isInstanceOfSatisfying(InvalidRequestDataException.class,
                        ex -> assertThat(ex.getDetails()).containsKey("dateSlotId"));
    }

    @Test
    void dateSlotFromAnotherRequestIsRejected() {
        scheduled(RequestStatus.OPEN);
        RequestDateSlot otherSlot = slot();
        otherSlot.setRequestId(11L);

        assertThatThrownBy(() -> service.create(REQUEST_ID, validDto(), PROVIDER))
                .isInstanceOfSatisfying(InvalidRequestDataException.class,
                        ex -> assertThat(ex.getDetails()).containsKey("dateSlotId"));
    }

    @Test
    void proposedDateOutsideTheSlotIsRejected() {
        scheduled(RequestStatus.OPEN);
        slot();
        CreateQuoteDTO dto = validDto();
        dto.setProposedDate(NOW.plus(Duration.ofDays(2)));

        assertThatThrownBy(() -> service.create(REQUEST_ID, dto, PROVIDER))
                .isInstanceOfSatisfying(InvalidRequestDataException.class,
                        ex -> assertThat(ex.getDetails()).containsKey("proposedDate"));
    }

    @Test
    void validUntilInThePastIsRejected() {
        scheduled(RequestStatus.OPEN);
        slot();
        CreateQuoteDTO dto = validDto();
        dto.setValidUntil(NOW.minus(Duration.ofHours(1)));

        assertThatThrownBy(() -> service.create(REQUEST_ID, dto, PROVIDER))
                .isInstanceOfSatisfying(InvalidRequestDataException.class,
                        ex -> assertThat(ex.getDetails()).containsKey("validUntil"));
    }

    @Test
    void validUntilBeyondSevenDaysIsRejected() {
        scheduled(RequestStatus.OPEN);
        slot();
        CreateQuoteDTO dto = validDto();
        dto.setValidUntil(NOW.plus(Duration.ofDays(8)));

        assertThatThrownBy(() -> service.create(REQUEST_ID, dto, PROVIDER))
                .isInstanceOfSatisfying(InvalidRequestDataException.class,
                        ex -> assertThat(ex.getDetails()).containsKey("validUntil"));
    }

    @Test
    void quotingAnUnknownRequestReturnsNotFound() {
        when(requestRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(99L, validDto(), PROVIDER))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(quoteRepository, never()).save(any(Quote.class));
    }

    // ---------------------------------------------------------------------------------------------
    // findByRequest (RF3.7)
    // ---------------------------------------------------------------------------------------------

    @Test
    void ownerClientSeesEveryQuote() {
        scheduled(RequestStatus.OPEN);
        Quote first = quote(30L, PROVIDER_ID, QuoteStatus.OPEN, NOW.plus(Duration.ofDays(2)));
        Quote second = quote(31L, OTHER_PROVIDER.userId(), QuoteStatus.OPEN, NOW.plus(Duration.ofDays(2)));
        when(quoteRepository.findByRequestIdOrderByCreatedAtAsc(REQUEST_ID))
                .thenReturn(List.of(first, second));

        assertThat(service.findByRequest(REQUEST_ID, CLIENT)).hasSize(2);
    }

    @Test
    void anotherClientCannotSeeTheQuotes() {
        scheduled(RequestStatus.OPEN);

        assertThatThrownBy(() -> service.findByRequest(REQUEST_ID, OTHER_CLIENT))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void providerSeesOnlyItsOwnQuote() {
        scheduled(RequestStatus.OPEN);
        Quote own = quote(30L, PROVIDER_ID, QuoteStatus.OPEN, NOW.plus(Duration.ofDays(2)));
        when(quoteRepository.findByRequestIdAndProviderIdOrderByCreatedAtAsc(REQUEST_ID, PROVIDER_ID))
                .thenReturn(List.of(own));

        assertThat(service.findByRequest(REQUEST_ID, PROVIDER)).hasSize(1);
        verify(quoteRepository, never()).findByRequestIdOrderByCreatedAtAsc(anyLong());
    }

    @Test
    void adminSeesEveryQuote() {
        scheduled(RequestStatus.OPEN);
        Quote first = quote(30L, PROVIDER_ID, QuoteStatus.OPEN, NOW.plus(Duration.ofDays(2)));
        Quote second = quote(31L, OTHER_PROVIDER.userId(), QuoteStatus.OPEN, NOW.plus(Duration.ofDays(2)));
        when(quoteRepository.findByRequestIdOrderByCreatedAtAsc(REQUEST_ID))
                .thenReturn(List.of(first, second));

        assertThat(service.findByRequest(REQUEST_ID, ADMIN)).hasSize(2);
    }

    @Test
    void internalServiceCannotSeeQuotes() {
        scheduled(RequestStatus.OPEN);

        assertThatThrownBy(() -> service.findByRequest(REQUEST_ID, SERVICE))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    // ---------------------------------------------------------------------------------------------
    // accept (RF3.8, RN-04)
    // ---------------------------------------------------------------------------------------------

    @Test
    void clientAcceptsAnOpenQuote() {
        scheduled(RequestStatus.OPEN);
        quote(QUOTE_ID, PROVIDER_ID, QuoteStatus.OPEN, NOW.plus(Duration.ofDays(2)));

        RequestResponseDTO result = service.accept(REQUEST_ID, QUOTE_ID, CLIENT);

        assertThat(result.getStatus()).isEqualTo(RequestStatus.ACCEPTED);
        assertThat(result.getProviderId()).isEqualTo(PROVIDER_ID);
        assertThat(result.getAgreedValue()).isEqualByComparingTo("120000.00");
        verify(quoteRepository).changeStatus(REQUEST_ID, QuoteStatus.OPEN, QuoteStatus.REJECTED, QUOTE_ID);
        verify(notificationClient).notifyStatusChanged(any(ServiceRequest.class));
        verify(journal).statusChanged(any(ServiceRequest.class), org.mockito.ArgumentMatchers.eq(RequestStatus.OPEN),
                org.mockito.ArgumentMatchers.eq(CLIENT), org.mockito.ArgumentMatchers.isNull());
    }

    @Test
    void anotherClientCannotAcceptAQuote() {
        scheduled(RequestStatus.OPEN);

        assertThatThrownBy(() -> service.accept(REQUEST_ID, QUOTE_ID, OTHER_CLIENT))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void providerCannotAcceptAQuote() {
        scheduled(RequestStatus.OPEN);

        assertThatThrownBy(() -> service.accept(REQUEST_ID, QUOTE_ID, PROVIDER))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void acceptedRequestCannotAcceptAnotherQuote() {
        scheduled(RequestStatus.ACCEPTED);

        assertThatThrownBy(() -> service.accept(REQUEST_ID, QUOTE_ID, CLIENT))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("INVALID_STATUS_TRANSITION");
    }

    @Test
    void acceptingAnUnknownQuoteReturnsNotFound() {
        scheduled(RequestStatus.OPEN);
        when(quoteRepository.findByIdAndRequestId(99L, REQUEST_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.accept(REQUEST_ID, 99L, CLIENT))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void rejectedQuoteCannotBeAccepted() {
        scheduled(RequestStatus.OPEN);
        quote(QUOTE_ID, PROVIDER_ID, QuoteStatus.REJECTED, NOW.plus(Duration.ofDays(2)));

        assertThatThrownBy(() -> service.accept(REQUEST_ID, QUOTE_ID, CLIENT))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("QUOTE_NOT_OPEN");
    }

    @Test
    void expiredQuoteIsMarkedExpiredAndCannotBeAccepted() {
        scheduled(RequestStatus.OPEN);
        Quote expired = quote(QUOTE_ID, PROVIDER_ID, QuoteStatus.OPEN, NOW.minus(Duration.ofHours(1)));

        assertThatThrownBy(() -> service.accept(REQUEST_ID, QUOTE_ID, CLIENT))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("QUOTE_EXPIRED");
        assertThat(expired.getStatus()).isEqualTo(QuoteStatus.EXPIRED);
        verify(quoteRepository).save(expired);
        verify(quoteRepository, never()).changeStatus(any(), any(), any(), any());
    }

    // ---------------------------------------------------------------------------------------------
    // Ayudas
    // ---------------------------------------------------------------------------------------------

    private ServiceRequest scheduled(RequestStatus status) {
        ServiceRequest request = new ServiceRequest();
        request.setId(REQUEST_ID);
        request.setClientId(CLIENT_ID);
        request.setServiceTypeId(7L);
        request.setMode(RequestMode.SCHEDULED);
        request.setStatus(status);
        request.setDescription("Revisar la nevera, no enfría");
        request.setAddress("Calle 10 # 5-20");
        request.setZoneId(3L);
        when(requestRepository.findById(REQUEST_ID)).thenReturn(Optional.of(request));
        return request;
    }

    private RequestDateSlot slot() {
        RequestDateSlot slot = new RequestDateSlot();
        slot.setId(SLOT_ID);
        slot.setRequestId(REQUEST_ID);
        slot.setStartsAt(NOW.plus(Duration.ofDays(1)));
        slot.setEndsAt(NOW.plus(Duration.ofDays(1)).plus(Duration.ofHours(3)));
        when(slotRepository.findById(SLOT_ID)).thenReturn(Optional.of(slot));
        return slot;
    }

    private CreateQuoteDTO validDto() {
        CreateQuoteDTO dto = new CreateQuoteDTO();
        dto.setDateSlotId(SLOT_ID);
        dto.setPrice(new BigDecimal("120000.00"));
        dto.setProposedDate(NOW.plus(Duration.ofDays(1)).plus(Duration.ofHours(1)));
        dto.setDurationMinutes(90);
        dto.setValidUntil(NOW.plus(Duration.ofDays(5)));
        return dto;
    }

    private Quote quote(Long id, Long providerId, QuoteStatus status, Instant validUntil) {
        Quote quote = new Quote();
        quote.setId(id);
        quote.setRequestId(REQUEST_ID);
        quote.setProviderId(providerId);
        quote.setPrice(new BigDecimal("120000.00"));
        quote.setStatus(status);
        quote.setValidUntil(validUntil);
        when(quoteRepository.findByIdAndRequestId(id, REQUEST_ID)).thenReturn(Optional.of(quote));
        return quote;
    }
}
