package co.fixgo.request.repositories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.fixgo.request.models.Message;
import co.fixgo.request.models.RequestMode;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.security.ActorRole;
import co.fixgo.request.support.MySqlContainerConfig;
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
 * La tabla messages (V7) contra MySQL 8 real.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(MySqlContainerConfig.class)
class MessageRepositoryIT {

    @Autowired
    private MessageRepository messages;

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
        request.setZoneId(3L);
        request.setMode(RequestMode.SCHEDULED);
        request.setStatus(RequestStatus.OPEN);
        request.setDescription("Revisar la nevera");
        request.setAddress("Calle 10 # 5-20, Neiva");
        requestId = requests.saveAndFlush(request).getId();
    }

    @Test
    void eachConversationIsReadInOrder() {
        messages.saveAndFlush(new Message(requestId, 201L, 201L, ActorRole.PROVIDER, "Puedo el sábado", null, now.plusSeconds(30)));
        messages.saveAndFlush(new Message(requestId, 201L, 55L, ActorRole.CLIENT, "Hola", null, now));
        messages.saveAndFlush(new Message(requestId, 202L, 55L, ActorRole.CLIENT, "Hola otro", null, now));

        assertThat(messages.findByRequestIdAndProviderIdOrderBySentAtAscIdAsc(requestId, 201L))
                .extracting(Message::getBody).containsExactly("Hola", "Puedo el sábado");
    }

    @Test
    void anEmptyMessageIsRejectedByTheDatabase() {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO messages (request_id, provider_id, sender_id, sender_role) "
                + "VALUES (?, 201, 55, 'CLIENT')", requestId)).isInstanceOf(DataAccessException.class);
    }
}
