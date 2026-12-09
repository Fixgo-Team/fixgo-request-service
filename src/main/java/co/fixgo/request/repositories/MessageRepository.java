package co.fixgo.request.repositories;

import co.fixgo.request.models.Message;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Mensajes de las solicitudes (RF5.4).
 */
public interface MessageRepository extends JpaRepository<Message, Long> {

    List<Message> findByRequestIdAndProviderIdOrderBySentAtAscIdAsc(Long requestId, Long providerId);
}
