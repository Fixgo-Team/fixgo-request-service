package co.fixgo.request.repositories;

import co.fixgo.request.models.RequestDeadline;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

/**
 * Plazos de las solicitudes (RF3.9, RNF-29).
 */
public interface RequestDeadlineRepository extends JpaRepository<RequestDeadline, Long> {

    /** Ids de los plazos pendientes que ya vencieron, del más antiguo al más reciente. */
    @Query("SELECT d.id FROM RequestDeadline d WHERE d.status = co.fixgo.request.models.RequestDeadline.Status.PENDING "
            + "AND d.dueAt <= :now ORDER BY d.dueAt, d.id")
    List<Long> findDueIds(@Param("now") Instant now);

    /** Bloquea un plazo para cumplirlo; si otra instancia ya lo tiene, lo salta (SKIP LOCKED) y devuelve vacío. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("SELECT d FROM RequestDeadline d WHERE d.id = :id")
    Optional<RequestDeadline> lockForProcessing(@Param("id") Long id);

    boolean existsByRequestIdAndTypeAndCycle(Long requestId, RequestDeadline.Type type, int cycle);

    /** Cancela los plazos pendientes de un tipo cuando ya no aplican (la solicitud salió del estado que vigilaban). */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE RequestDeadline d SET d.status = co.fixgo.request.models.RequestDeadline.Status.CANCELLED "
            + "WHERE d.requestId = :requestId AND d.type = :type "
            + "AND d.status = co.fixgo.request.models.RequestDeadline.Status.PENDING")
    int cancelPending(@Param("requestId") Long requestId, @Param("type") RequestDeadline.Type type);
}
