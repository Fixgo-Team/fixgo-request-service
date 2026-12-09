package co.fixgo.request.repositories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.fixgo.request.models.RequestMode;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.models.StatusChange;
import co.fixgo.request.security.ActorRole;
import co.fixgo.request.support.MySqlContainerConfig;
import java.math.BigDecimal;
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
 * La tabla request_status_history (V5) contra MySQL 8 real.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(MySqlContainerConfig.class)
class StatusChangeRepositoryIT {

    @Autowired
    private StatusChangeRepository history;

    @Autowired
    private ServiceRequestRepository requests;

    @Autowired
    private JdbcTemplate jdbc;

    private final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private Long requestId;

    @BeforeEach
    void setUp() {
        ServiceRequest request = new ServiceRequest();
        request.setClientId(55L);
        request.setServiceTypeId(7L);
        request.setMode(RequestMode.URGENT);
        request.setStatus(RequestStatus.PENDING);
        request.setDescription("El carro no enciende");
        request.setLatitude(new BigDecimal("2.927300"));
        request.setLongitude(new BigDecimal("-75.281900"));
        requestId = requests.saveAndFlush(request).getId();
    }

    @Test
    void savesAndReadsTheHistoryInOrder() {
        history.saveAndFlush(new StatusChange(requestId, RequestStatus.PENDING, RequestStatus.ACCEPTED, 9L,
                ActorRole.SERVICE, null, now.plusSeconds(60)));
        history.saveAndFlush(new StatusChange(requestId, null, RequestStatus.PENDING, 55L, ActorRole.CLIENT, null, now));

        assertThat(history.findByRequestIdOrderByChangedAtAscIdAsc(requestId))
                .extracting(StatusChange::getToStatus)
                .containsExactly(RequestStatus.PENDING, RequestStatus.ACCEPTED);
    }

    @Test
    void aCancellationWithoutReasonIsRejectedByTheDatabase() {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO request_status_history (request_id, from_status, to_status) "
                + "VALUES (?, 'PENDING', 'CANCELLED')", requestId)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void theHistoryNeedsAnExistingRequest() {
        assertThatThrownBy(() -> history.saveAndFlush(new StatusChange(999_999L, null, RequestStatus.PENDING, 55L,
                ActorRole.CLIENT, null, now))).isInstanceOf(DataAccessException.class);
    }
}
