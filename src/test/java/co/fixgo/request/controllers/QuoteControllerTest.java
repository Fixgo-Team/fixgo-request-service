package co.fixgo.request.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.fixgo.request.clients.NotificationClient;
import co.fixgo.request.config.ClockConfig;
import co.fixgo.request.config.SecurityConfig;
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
import co.fixgo.request.security.ApiSecurityErrorHandler;
import co.fixgo.request.security.JwtCurrentActorProvider;
import co.fixgo.request.services.RequestJournal;
import co.fixgo.request.services.impl.QuoteServiceImpl;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Capa HTTP de las cotizaciones: rutas, validación del cuerpo, códigos de respuesta y wrapper ApiResponse.
 * Usa el servicio real con repositorios simulados.
 */
@WebMvcTest(QuoteController.class)
@Import({SecurityConfig.class, ApiSecurityErrorHandler.class, JwtCurrentActorProvider.class,
        QuoteServiceImpl.class, QuoteMapper.class, RequestMapper.class, RequestTransitionPolicy.class,
        ClockConfig.class})
class QuoteControllerTest {

    @MockitoBean
    private RequestJournal journal;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ServiceRequestRepository requestRepository;

    @MockitoBean
    private RequestDateSlotRepository slotRepository;

    @MockitoBean
    private QuoteRepository quoteRepository;

    @MockitoBean
    private NotificationClient notificationClient;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private final Instant tomorrow = Instant.now().truncatedTo(ChronoUnit.SECONDS).plus(Duration.ofDays(1));

    @BeforeEach
    void setUp() {
        ServiceRequest request = new ServiceRequest();
        request.setId(10L);
        request.setClientId(55L);
        request.setServiceTypeId(7L);
        request.setMode(RequestMode.SCHEDULED);
        request.setStatus(RequestStatus.OPEN);
        request.setDescription("Revisar la nevera");
        request.setAddress("Calle 10 # 5-20");
        request.setZoneId(3L);
        when(requestRepository.findById(10L)).thenReturn(Optional.of(request));
        when(requestRepository.save(any(ServiceRequest.class))).thenAnswer(invocation -> invocation.getArgument(0));

        RequestDateSlot slot = new RequestDateSlot(10L, tomorrow, tomorrow.plus(Duration.ofHours(3)));
        slot.setId(20L);
        when(slotRepository.findById(20L)).thenReturn(Optional.of(slot));
        when(quoteRepository.save(any(Quote.class))).thenAnswer(invocation -> {
            Quote quote = invocation.getArgument(0);
            if (quote.getId() == null) {
                quote.setId(30L);
            }
            return quote;
        });
    }

    @Test
    void providerSendsAQuoteAndGets201WithLocation() throws Exception {
        mockMvc.perform(post("/api/v1/requests/10/quotes").with(user(77L, "PROVIDER"))
                        .contentType(MediaType.APPLICATION_JSON).content(validBody()))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", org.hamcrest.Matchers.endsWith("/api/v1/requests/10/quotes/30")))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("OPEN"))
                .andExpect(jsonPath("$.data.providerId").value(77));
    }

    @Test
    void invalidQuoteBodyReturns400WithEachField() throws Exception {
        mockMvc.perform(post("/api/v1/requests/10/quotes").with(user(77L, "PROVIDER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"price\":-5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.error.details.price").exists())
                .andExpect(jsonPath("$.error.details.dateSlotId").exists());
    }

    @Test
    void clientCannotSendAQuote() throws Exception {
        mockMvc.perform(post("/api/v1/requests/10/quotes").with(user(55L, "CLIENT"))
                        .contentType(MediaType.APPLICATION_JSON).content(validBody()))
                .andExpect(status().isForbidden());
    }

    @Test
    void withoutTokenReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/requests/10/quotes"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void ownerListsTheQuotes() throws Exception {
        when(quoteRepository.findByRequestIdOrderByCreatedAtAsc(10L)).thenReturn(List.of(quote(30L, 77L)));

        mockMvc.perform(get("/api/v1/requests/10/quotes").with(user(55L, "CLIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    void ownerAcceptsAQuoteAndTheRequestIsAssigned() throws Exception {
        Quote quote = quote(30L, 77L);
        when(quoteRepository.findByIdAndRequestId(30L, 10L)).thenReturn(Optional.of(quote));

        mockMvc.perform(post("/api/v1/requests/10/quotes/30/accept").with(user(55L, "CLIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.data.providerId").value(77))
                .andExpect(jsonPath("$.data.agreedValue").value(120000.00));
    }

    @Test
    void acceptingAnUnknownQuoteReturns404() throws Exception {
        when(quoteRepository.findByIdAndRequestId(99L, 10L)).thenReturn(Optional.empty());

        mockMvc.perform(post("/api/v1/requests/10/quotes/99/accept").with(user(55L, "CLIENT")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("RESOURCE_NOT_FOUND"));
    }

    private String validBody() {
        return "{\"dateSlotId\":20,\"price\":120000.00,\"proposedDate\":\"" + tomorrow.plus(Duration.ofHours(1))
                + "\",\"durationMinutes\":90,\"validUntil\":\"" + tomorrow.plus(Duration.ofDays(3)) + "\"}";
    }

    private Quote quote(Long id, Long providerId) {
        Quote quote = new Quote();
        quote.setId(id);
        quote.setRequestId(10L);
        quote.setProviderId(providerId);
        quote.setDateSlotId(20L);
        quote.setPrice(new BigDecimal("120000.00"));
        quote.setProposedDate(tomorrow.plus(Duration.ofHours(1)));
        quote.setDurationMinutes(90);
        quote.setValidUntil(tomorrow.plus(Duration.ofDays(3)));
        quote.setStatus(QuoteStatus.OPEN);
        return quote;
    }

    private JwtRequestPostProcessor user(Long userId, String role) {
        return jwt().jwt(token -> token.claim("userId", userId).claim("role", role))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
}
