package co.fixgo.request.services;

import co.fixgo.request.dto.MessageResponseDTO;
import co.fixgo.request.dto.SendMessageDTO;
import co.fixgo.request.security.CurrentActor;
import java.util.List;

/**
 * Mensajes entre el cliente y cada profesional que cotiza o queda asignado (RF5.4).
 */
public interface MessageService {

    /** Envía un mensaje. El chat se cierra cuando la solicitud termina, se cancela o vence. */
    MessageResponseDTO send(Long requestId, SendMessageDTO dto, CurrentActor actor);

    /**
     * Mensajes de una conversación, del más antiguo al más reciente.
     *
     * @param providerId profesional de la conversación; obligatorio para el cliente y el administrador, se ignora
     *                   para el profesional
     */
    List<MessageResponseDTO> findConversation(Long requestId, Long providerId, CurrentActor actor);
}
