package co.fixgo.request.dto;

import co.fixgo.request.models.QuoteStatus;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Cotización tal como la ven el cliente dueño, el profesional que la envió y el administrador.
 */
public class QuoteResponseDTO {

    private Long id;
    private Long requestId;
    private Long providerId;
    private Long dateSlotId;
    private BigDecimal price;
    private Instant proposedDate;
    private Integer durationMinutes;
    private Instant validUntil;
    private QuoteStatus status;
    private Instant createdAt;

    public QuoteResponseDTO() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getRequestId() {
        return requestId;
    }

    public void setRequestId(Long requestId) {
        this.requestId = requestId;
    }

    public Long getProviderId() {
        return providerId;
    }

    public void setProviderId(Long providerId) {
        this.providerId = providerId;
    }

    public Long getDateSlotId() {
        return dateSlotId;
    }

    public void setDateSlotId(Long dateSlotId) {
        this.dateSlotId = dateSlotId;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public Instant getProposedDate() {
        return proposedDate;
    }

    public void setProposedDate(Instant proposedDate) {
        this.proposedDate = proposedDate;
    }

    public Integer getDurationMinutes() {
        return durationMinutes;
    }

    public void setDurationMinutes(Integer durationMinutes) {
        this.durationMinutes = durationMinutes;
    }

    public Instant getValidUntil() {
        return validUntil;
    }

    public void setValidUntil(Instant validUntil) {
        this.validUntil = validUntil;
    }

    public QuoteStatus getStatus() {
        return status;
    }

    public void setStatus(QuoteStatus status) {
        this.status = status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
