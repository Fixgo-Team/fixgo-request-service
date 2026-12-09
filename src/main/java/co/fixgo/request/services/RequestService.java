package co.fixgo.request.services;

import co.fixgo.request.dto.CancelRequestDTO;
import co.fixgo.request.dto.ChangeStatusDTO;
import co.fixgo.request.dto.ConvertRequestDTO;
import co.fixgo.request.dto.CreateRequestDTO;
import co.fixgo.request.dto.RequestResponseDTO;
import co.fixgo.request.dto.StatusChangeDTO;
import co.fixgo.request.dto.UpdateRequestDTO;
import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.security.CurrentActor;
import java.time.LocalDate;
import java.util.List;

/**
 * Operaciones de negocio sobre las solicitudes (módulo 3 del SRS v3.1).
 * Cada operación recibe al actor y verifica su rol y su relación con la solicitud (RNF-16).
 */
public interface RequestService {

    /** RF3.1 y RF3.2: un cliente crea una solicitud urgente (PENDING) o programada (OPEN); el dueño es el actor. */
    RequestResponseDTO create(CreateRequestDTO dto, CurrentActor actor);

    /**
     * RF4.1: lista solicitudes con filtros opcionales. El cliente ve solo las suyas, el profesional solo las
     * que tiene asignadas y el administrador todas (puede filtrar por cliente).
     */
    List<RequestResponseDTO> findAll(Long clientId, RequestStatus status, CurrentActor actor);

    /** RF4.6: detalle de una solicitud; solo para su dueño, su profesional asignado o un administrador. */
    RequestResponseDTO findById(Long id, CurrentActor actor);

    /** RF3.3: el cliente dueño modifica una solicitud antes de que sea aceptada. */
    RequestResponseDTO update(Long id, UpdateRequestDTO dto, CurrentActor actor);

    /** RF3.4 y RN-08: cancela con motivo; nunca se borra físicamente. */
    RequestResponseDTO cancel(Long id, CancelRequestDTO dto, CurrentActor actor);

    /**
     * RF4.2 y tabla 26: avanza el estado. El profesional acepta una urgencia o el sistema la asigna (PENDING a ACCEPTED),
     * el profesional asignado avanza (ACCEPTED a ON_THE_WAY a IN_PROGRESS) y el sistema completa (RN-05) o expira (RF3.9).
     */
    RequestResponseDTO changeStatus(Long id, ChangeStatusDTO dto, CurrentActor actor);

    /**
     * RF3.6: dispatch avisa que nadie aceptó la urgencia a tiempo o que no hubo candidatos. Se avisa al cliente
     * para que la convierta a programada o la cancele; la urgencia sigue PENDING y la oferta sigue abierta.
     */
    RequestResponseDTO markUnanswered(Long id, CurrentActor actor);

    /**
     * RF4.5: historial filtrable por fecha de creación (desde y hasta, inclusive, hora de Colombia), estado y
     * subservicio. Cada filtro es opcional; con todos en null equivale a findAll(clientId, status, actor).
     */
    List<RequestResponseDTO> findAll(Long clientId, RequestStatus status, Long serviceTypeId,
                                     LocalDate from, LocalDate to, CurrentActor actor);

    /**
     * RF3.6: el cliente dueño convierte su urgencia sin profesional (PENDING) en programada (OPEN) con dirección,
     * zona y franjas. Se retiran las ofertas de dispatch y se avisa a los profesionales del subservicio y la zona.
     */
    RequestResponseDTO convertToScheduled(Long id, ConvertRequestDTO dto, CurrentActor actor);

    /** RF4.6 y RN-08: los cambios de estado de una solicitud, del más antiguo al más reciente. */
    List<StatusChangeDTO> findHistory(Long id, CurrentActor actor);
}
