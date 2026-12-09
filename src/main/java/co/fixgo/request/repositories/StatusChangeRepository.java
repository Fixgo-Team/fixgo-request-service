package co.fixgo.request.repositories;

import co.fixgo.request.models.StatusChange;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Historial de estados de las solicitudes (RF4.5, RN-08).
 */
public interface StatusChangeRepository extends JpaRepository<StatusChange, Long> {

    List<StatusChange> findByRequestIdOrderByChangedAtAscIdAsc(Long requestId);
}
