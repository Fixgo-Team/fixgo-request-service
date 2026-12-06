package co.fixgo.request.dto;

import co.fixgo.request.models.RequestStatus;
import jakarta.validation.constraints.NotNull;

/**
 * Cambio de estado de una solicitud (RF4.2 y tabla 26 del SRS). Para cancelar se usa PATCH /{id}/cancel (lleva motivo)
 * y para aceptar una programada, la aceptación de una cotización (RF3.8).
 */
public class ChangeStatusDTO {

    @NotNull(message = "El estado destino es obligatorio.")
    private RequestStatus status;

    // Solo cuando el sistema (dispatch) asigna el profesional de una urgencia: PENDING a ACCEPTED (RF3.5)
    private Long providerId;

    public ChangeStatusDTO() {
    }

    public ChangeStatusDTO(RequestStatus status, Long providerId) {
        this.status = status;
        this.providerId = providerId;
    }

    public RequestStatus getStatus() {
        return status;
    }

    public void setStatus(RequestStatus status) {
        this.status = status;
    }

    public Long getProviderId() {
        return providerId;
    }

    public void setProviderId(Long providerId) {
        this.providerId = providerId;
    }
}
