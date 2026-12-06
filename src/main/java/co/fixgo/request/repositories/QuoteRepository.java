package co.fixgo.request.repositories;

import co.fixgo.request.models.Quote;
import co.fixgo.request.models.QuoteStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Cotizaciones de las solicitudes de este servicio.
 */
public interface QuoteRepository extends JpaRepository<Quote, Long> {

    List<Quote> findByRequestIdOrderByCreatedAtAsc(Long requestId);

    List<Quote> findByRequestIdAndProviderIdOrderByCreatedAtAsc(Long requestId, Long providerId);

    Optional<Quote> findByIdAndRequestId(Long id, Long requestId);

    boolean existsByRequestIdAndProviderId(Long requestId, Long providerId);

    /**
     * Cambia de estado todas las cotizaciones de una solicitud que estén en un estado dado, excepto una.
     * Se usa al aceptar (las demás OPEN pasan a REJECTED), al editar (OPEN a OUTDATED, RF3.3) y al cancelar.
     *
     * @param exceptId id que no se toca; null para cambiarlas todas
     * @return cuántas cambió
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Quote q SET q.status = :target, q.updatedAt = CURRENT_TIMESTAMP "
            + "WHERE q.requestId = :requestId AND q.status = :current AND (:exceptId IS NULL OR q.id <> :exceptId)")
    int changeStatus(@Param("requestId") Long requestId,
                     @Param("current") QuoteStatus current,
                     @Param("target") QuoteStatus target,
                     @Param("exceptId") Long exceptId);
}
