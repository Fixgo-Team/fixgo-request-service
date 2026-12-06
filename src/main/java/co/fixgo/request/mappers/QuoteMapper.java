package co.fixgo.request.mappers;

import co.fixgo.request.dto.CreateQuoteDTO;
import co.fixgo.request.dto.QuoteResponseDTO;
import co.fixgo.request.models.Quote;
import co.fixgo.request.models.QuoteStatus;
import org.springframework.stereotype.Component;

/**
 * Convierte entre la entidad Quote y sus DTO. No tiene reglas de negocio.
 */
@Component
public class QuoteMapper {

    public Quote toEntity(Long requestId, Long providerId, CreateQuoteDTO dto) {
        Quote quote = new Quote();
        quote.setRequestId(requestId);
        quote.setProviderId(providerId);
        quote.setDateSlotId(dto.getDateSlotId());
        quote.setPrice(dto.getPrice());
        quote.setProposedDate(dto.getProposedDate());
        quote.setDurationMinutes(dto.getDurationMinutes());
        quote.setValidUntil(dto.getValidUntil());
        quote.setStatus(QuoteStatus.OPEN);
        return quote;
    }

    public QuoteResponseDTO toResponse(Quote quote) {
        QuoteResponseDTO dto = new QuoteResponseDTO();
        dto.setId(quote.getId());
        dto.setRequestId(quote.getRequestId());
        dto.setProviderId(quote.getProviderId());
        dto.setDateSlotId(quote.getDateSlotId());
        dto.setPrice(quote.getPrice());
        dto.setProposedDate(quote.getProposedDate());
        dto.setDurationMinutes(quote.getDurationMinutes());
        dto.setValidUntil(quote.getValidUntil());
        dto.setStatus(quote.getStatus());
        dto.setCreatedAt(quote.getCreatedAt());
        return dto;
    }
}
