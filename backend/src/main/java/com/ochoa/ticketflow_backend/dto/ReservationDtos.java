package com.ochoa.ticketflow_backend.dto;

import com.ochoa.ticketflow_backend.domain.ReservationStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

public final class ReservationDtos {

    private ReservationDtos() {
    }

    public record CreateReservationRequest(
        @NotNull Long showtimeId,
        @NotBlank @Email @Size(max = 255) String customerEmail,
        @NotEmpty @Size(max = 10, message = "Solo se permiten hasta 10 asientos por reserva")
        List<@NotNull Long> showtimeSeatIds
    ) {
    }

    public record ReservationItemResponse(
        Long showtimeSeatId,
        String section,
        String rowLabel,
        Integer seatNumber,
        Long priceCents,
        boolean active
    ) {
    }

    public record ReservationResponse(
        Long id,
        Long showtimeId,
        String customerEmail,
        ReservationStatus status,
        Long totalCents,
        String currency,
        Instant expiresAt,
        String idempotencyKey,
        Instant createdAt,
        Instant updatedAt,
        List<ReservationItemResponse> items
    ) {
    }

    public record ReservationCreationResult(
        ReservationResponse reservation,
        boolean replayed
    ) {
    }
}
