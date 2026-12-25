package com.ochoa.ticketflow_backend.dto;

import com.ochoa.ticketflow_backend.domain.SeatStatus;
import com.ochoa.ticketflow_backend.domain.ShowtimeStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.time.Instant;
import java.util.Map;

public final class ShowtimeDtos {

    private ShowtimeDtos() {
    }

    public record CreateShowtimeRequest(
        @NotNull Long venueId,
        @NotNull Instant startsAt,
        @NotNull Instant endsAt,
        @NotNull @Positive Long defaultPriceCents,
        @Pattern(regexp = "^[A-Z]{3}$", message = "La moneda debe ser un codigo ISO de 3 letras mayusculas (ej. MXN)")
        String currency,
        Map<String, Long> sectionPrices
    ) {
    }

    public record UpdateShowtimeStatusRequest(
        @NotNull ShowtimeStatus status
    ) {
    }

    public record ShowtimeResponse(
        Long id,
        Long eventId,
        String eventTitle,
        Long venueId,
        String venueName,
        Instant startsAt,
        Instant endsAt,
        ShowtimeStatus status,
        long totalSeats
    ) {
    }

    public record ShowtimeSeatResponse(
        Long showtimeSeatId,
        Long seatId,
        String section,
        String rowLabel,
        Integer seatNumber,
        Long priceCents,
        String currency,
        SeatStatus status,
        Instant holdExpiresAt
    ) {
    }
}
