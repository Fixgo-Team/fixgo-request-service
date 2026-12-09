package co.fixgo.request.repositories;

import co.fixgo.request.models.RequestPhoto;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Fotos de las solicitudes (RF3.1, RF3.2).
 */
public interface RequestPhotoRepository extends JpaRepository<RequestPhoto, Long> {

    List<RequestPhoto> findByRequestIdOrderByPositionAsc(Long requestId);

    Optional<RequestPhoto> findByIdAndRequestId(Long id, Long requestId);
}
