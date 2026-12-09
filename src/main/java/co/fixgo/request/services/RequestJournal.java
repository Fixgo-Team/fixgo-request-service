package co.fixgo.request.services;

import co.fixgo.request.models.RequestStatus;
import co.fixgo.request.models.ServiceRequest;
import co.fixgo.request.security.CurrentActor;

/**
 * Diario de la solicitud: todo cambio de estado pasa por aquí después de guardarse (RN-08).
 * Un solo punto para lo que debe ocurrir en cada cambio: el historial (RF4.5) y, en adelante, los plazos y la
 * auditoría, sin repetir esa lógica en cada operación.
 */
public interface RequestJournal {

    /**
     * @param request la solicitud ya guardada, con su estado nuevo
     * @param from    estado anterior; null al crearla
     * @param actor   quién hizo el cambio
     * @param reason  motivo (obligatorio al cancelar, RF3.4); null si no aplica
     */
    void statusChanged(ServiceRequest request, RequestStatus from, CurrentActor actor, String reason);

    /**
     * Operación sobre la solicitud que no cambia su estado (por ejemplo, editarla o cotizarla): queda en la
     * auditoría (BD-06).
     *
     * @param action acción en mayúsculas, por ejemplo REQUEST_UPDATED
     * @param module módulo, por ejemplo requests o quotes
     */
    void activity(Long requestId, CurrentActor actor, String action, String module);
}
