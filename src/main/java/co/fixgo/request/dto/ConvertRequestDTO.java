package co.fixgo.request.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * RF3.6: lo que falta para convertir una urgencia sin respuesta en programada (RF3.2): dirección, zona y franjas.
 * La descripción, el subservicio, las fotos y el vehículo se conservan.
 */
public record ConvertRequestDTO(
        @NotBlank(message = "La dirección es obligatoria.")
        @Size(max = 255, message = "La dirección admite máximo 255 caracteres.")
        String address,

        @NotNull(message = "La zona es obligatoria.")
        @Positive(message = "La zona no es válida.")
        Long zoneId,

        @NotEmpty(message = "Ofrece al menos una franja horaria.")
        List<@Valid DateSlotDTO> dateSlots) {
}
