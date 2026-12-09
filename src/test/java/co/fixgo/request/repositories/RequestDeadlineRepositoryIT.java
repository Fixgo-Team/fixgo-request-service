package co.fixgo.request.repositories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.fixgo.request.models.RequestDeadline;
import co.fixgo.request.models.RequestMode;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.support.MySqlContainerConfig;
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

/**
 * La tabla request_deadlines (V6) contra MySQL 8 real: plazos vencidos, bloqueo SKIP LOCKED y cancelación.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(MySqlContainerConfig.class)
class RequestDeadlineRepositoryIT {

    @Autowired
    private RequestDeadlineRepository deadlines;

    @Autowired
    private ServiceRequestRepository requests;

    private final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private Long requestId;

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
    }

    @Test
    void findsOnlyPendingDeadlinesThatAreDue() {
        RequestDeadline due = deadlines.saveAndFlush(new RequestDeadline(requestId,
                RequestDeadline.Type.SCHEDULED_EXPIRY, now.minus(Duration.ofMinutes(1))));
        deadlines.saveAndFlush(new RequestDeadline(requestId, RequestDeadline.Type.ON_THE_WAY_DELAY,
                now.plus(Duration.ofDays(1))));

        assertThat(deadlines.findDueIds(now)).containsExactly(due.getId());
        assertThat(deadlines.lockForProcessing(due.getId())).isPresent();
        assertThat(deadlines.existsByRequestIdAndTypeAndCycle(requestId, RequestDeadline.Type.SCHEDULED_EXPIRY, 1)).isTrue();
    }

    @Test
    void cancelPendingOnlyTouchesThatType() {
        deadlines.saveAndFlush(new RequestDeadline(requestId, RequestDeadline.Type.SCHEDULED_EXPIRY, now));
        deadlines.saveAndFlush(new RequestDeadline(requestId, RequestDeadline.Type.ON_THE_WAY_DELAY, now));

        assertThat(deadlines.cancelPending(requestId, RequestDeadline.Type.SCHEDULED_EXPIRY)).isEqualTo(1);
        assertThat(deadlines.findDueIds(now.plusSeconds(1))).hasSize(1);
    }

    @Test
    void oneDeadlineOfEachTypePerRequestAndCycle() {
        deadlines.saveAndFlush(new RequestDeadline(requestId, RequestDeadline.Type.SCHEDULED_EXPIRY, now));

        assertThatThrownBy(() -> deadlines.saveAndFlush(new RequestDeadline(requestId,
                RequestDeadline.Type.SCHEDULED_EXPIRY, now.plusSeconds(60)))).isInstanceOf(DataAccessException.class);
    }
}
