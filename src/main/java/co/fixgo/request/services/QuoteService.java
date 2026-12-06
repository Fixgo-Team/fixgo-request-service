package co.fixgo.request.services;

import co.fixgo.request.dto.CreateQuoteDTO;
import co.fixgo.request.dto.QuoteResponseDTO;
import co.fixgo.request.dto.RequestResponseDTO;
import co.fixgo.request.security.CurrentActor;
import java.util.List;

/**
 * Cotizaciones de las solicitudes programadas (RF3.7, RF3.8, RN-04).
 */
public interface QuoteService {

    /** RF3.7: el profesional cotiza una solicitud programada abierta. */
    QuoteResponseDTO create(Long requestId, CreateQuoteDTO dto, CurrentActor actor);

    /** RF3.8: el cliente dueño y el administrador ven todas; cada profesional, solo la suya. */
    List<QuoteResponseDTO> findByRequest(Long requestId, CurrentActor actor);

    /** RF3.8 y RN-04: el cliente acepta una; las demás se rechazan y el profesional queda asignado. */
    RequestResponseDTO accept(Long requestId, Long quoteId, CurrentActor actor);
}
