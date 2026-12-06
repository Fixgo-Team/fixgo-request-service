package co.fixgo.request.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Datos de una cotización (RF3.7). El profesional no viaja en el JSON: sale del JWT.
 * Las reglas que dependen de la solicitud (franja, fecha dentro de la franja, validez máxima) se validan en el servicio.
 */
public class CreateQuoteDTO {

    @NotNull(message = "La franja es obligatoria.")
    private Long dateSlotId;

    @NotNull(message = "El precio es obligatorio.")
    @Positive(message = "El precio debe ser mayor que cero.")
    private BigDecimal price;

    @NotNull(message = "La fecha propuesta es obligatoria.")
    private Instant proposedDate;

    @NotNull(message = "La duración es obligatoria.")
    @Positive(message = "La duración debe ser mayor que cero.")
    @Max(value = 1440, message = "La duración admite máximo 1440 minutos (un día).")
    private Integer durationMinutes;

    @NotNull(message = "La validez es obligatoria.")
    private Instant validUntil;

    public CreateQuoteDTO() {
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
}
