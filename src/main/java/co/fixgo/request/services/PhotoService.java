package co.fixgo.request.services;

import co.fixgo.request.dto.AddPhotoDTO;
import co.fixgo.request.dto.PhotoResponseDTO;
import co.fixgo.request.security.CurrentActor;
import java.util.List;

/**
 * Fotos de una solicitud (RF3.1, RF3.2): hasta 3 en una urgencia y 5 en una programada.
 */
public interface PhotoService {

    /** El cliente dueño agrega una foto mientras la solicitud se puede editar (PENDING u OPEN). */
    PhotoResponseDTO add(Long requestId, AddPhotoDTO dto, CurrentActor actor);

    /**
     * Fotos en orden. Las ven el cliente dueño, el profesional asignado, el administrador, el sistema y, mientras la
     * solicitud está abierta (PENDING u OPEN), cualquier profesional para decidir si la toma o la cotiza.
     */
    List<PhotoResponseDTO> findAll(Long requestId, CurrentActor actor);

    /** El cliente dueño quita una foto mientras la solicitud se puede editar. */
    void delete(Long requestId, Long photoId, CurrentActor actor);
}
