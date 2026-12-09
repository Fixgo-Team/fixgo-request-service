package co.fixgo.request.repositories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.fixgo.request.models.Quote;
import co.fixgo.request.models.QuoteStatus;
import co.fixgo.request.models.RequestDateSlot;
import co.fixgo.request.models.RequestMode;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.support.MySqlContainerConfig;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Prueba la tabla quotes contra un MySQL 8 real: las reglas de BD-05 se cumplen aunque el código falle.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(MySqlContainerConfig.class)
class QuoteRepositoryIT {

    @Autowired
    private QuoteRepository quotes;

    @Autowired
    private ServiceRequestRepository requests;

    @Autowired
    private RequestDateSlotRepository slots;

    @Autowired
    private JdbcTemplate jdbc;

    private final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private Long requestId;
    private Long slotId;

    @BeforeEach
    void setUp() {
        ServiceRequest request = new ServiceRequest();
        request.setClientId(55L);
        request.setServiceTypeId(7L);
        request.setZoneId(3L);
        request.setMode(RequestMode.SCHEDULED);
        request.setStatus(RequestStatus.OPEN);
        request.setDescription("Revisar la nevera");
        request.setAddress("Calle 10 # 5-20, Neiva");
        requestId = requests.saveAndFlush(request).getId();
        Instant start = now.plus(Duration.ofDays(1));
        slotId = slots.saveAndFlush(new RequestDateSlot(requestId, start, start.plus(Duration.ofHours(3)))).getId();
    }

    @Test
    void savesAndReadsAQuote() {
        Quote saved = quotes.saveAndFlush(quote(201L));

        assertThat(quotes.findByIdAndRequestId(saved.getId(), requestId)).isPresent();
        assertThat(quotes.existsByRequestIdAndProviderId(requestId, 201L)).isTrue();
    }

    @Test
    void sameProviderCannotQuoteTwice() {
        quotes.saveAndFlush(quote(201L));

        assertThatThrownBy(() -> quotes.saveAndFlush(quote(201L)))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void databaseAllowsOnlyOneAcceptedQuotePerRequest() {
        quotes.saveAndFlush(quote(201L));
        quotes.saveAndFlush(quote(202L));

        jdbc.update("UPDATE quotes SET status = 'ACCEPTED' WHERE request_id = ? AND provider_id = 201", requestId);
        // RN-04: la columna generada accepted_request_id + UNIQUE rechaza una segunda aceptada
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE quotes SET status = 'ACCEPTED' WHERE request_id = ? AND provider_id = 202", requestId))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void checkRejectsANonPositivePrice() {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO quotes (request_id, provider_id, date_slot_id, price, "
                        + "proposed_date, duration_minutes, valid_until) VALUES (?, 203, ?, 0, ?, 60, ?)",
                requestId, slotId, java.sql.Timestamp.from(now.plus(Duration.ofDays(1))),
                java.sql.Timestamp.from(now.plus(Duration.ofDays(2)))))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void checkRejectsAValidityLongerThanSevenDays() {
        Quote quote = quote(204L);
        quote.setValidUntil(now.plus(Duration.ofDays(9)));

        assertThatThrownBy(() -> quotes.saveAndFlush(quote))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void changeStatusUpdatesEveryOpenQuoteExceptTheChosenOne() {
        Quote chosen = quotes.saveAndFlush(quote(201L));
        quotes.saveAndFlush(quote(202L));
        quotes.saveAndFlush(quote(203L));

        int changed = quotes.changeStatus(requestId, QuoteStatus.OPEN, QuoteStatus.REJECTED, chosen.getId());

        assertThat(changed).isEqualTo(2);
        assertThat(quotes.findById(chosen.getId())).get()
                .extracting(Quote::getStatus).isEqualTo(QuoteStatus.OPEN);
    }

    @Test
    void deletingASlotKeepsTheQuoteWithoutIt() {
        Quote saved = quotes.saveAndFlush(quote(201L));

        slots.deleteByRequestId(requestId);
        slots.flush();

        // Se lee directo de la tabla: la entidad en memoria todavía conserva el valor anterior
        Long slotAfter = jdbc.queryForObject("SELECT date_slot_id FROM quotes WHERE id = ?", Long.class, saved.getId());
        assertThat(slotAfter).isNull();
    }

    @Test
    void overdueOpenQuotesExpire() {
        Quote overdue = quotes.saveAndFlush(quote(301L));
        Quote valid = quotes.saveAndFlush(quote(302L));

        // RF3.7: a los 6 días la primera ya venció (validez de 5) y la otra se dejó con 7
        jdbc.update("UPDATE quotes SET valid_until = ? WHERE id = ?",
                java.sql.Timestamp.from(now.plus(Duration.ofDays(7))), valid.getId());
        assertThat(quotes.expireOverdue(now.plus(Duration.ofDays(6)))).isEqualTo(1);
        assertThat(quotes.findById(overdue.getId())).get().extracting(Quote::getStatus).isEqualTo(QuoteStatus.EXPIRED);
        assertThat(quotes.findById(valid.getId())).get().extracting(Quote::getStatus).isEqualTo(QuoteStatus.OPEN);
    }

    private Quote quote(Long providerId) {
        Quote quote = new Quote();
        quote.setRequestId(requestId);
        quote.setProviderId(providerId);
        quote.setDateSlotId(slotId);
        quote.setPrice(new BigDecimal("120000.00"));
        quote.setProposedDate(now.plus(Duration.ofDays(1)).plus(Duration.ofHours(1)));
        quote.setDurationMinutes(90);
        quote.setValidUntil(now.plus(Duration.ofDays(5)));
        quote.setStatus(QuoteStatus.OPEN);
        return quote;
    }
}
