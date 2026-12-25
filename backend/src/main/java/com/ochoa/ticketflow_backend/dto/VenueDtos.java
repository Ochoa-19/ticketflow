package com.ochoa.ticketflow_backend.dto;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;

public final class VenueDtos {

    private VenueDtos() {
    }

    public record CreateVenueRequest(
        @NotBlank @Size(max = 150) String name,
        @NotBlank @Size(max = 100) String city,
        @NotBlank @Size(max = 255) String address
    ) {
    }

    public record VenueResponse(
        Long id,
        String name,
        String city,
        String address,
        Instant createdAt
    ) {
    }

    public record GenerateSeatsRequest(
        @NotBlank @Size(max = 60) String section,
        @NotEmpty List<@NotBlank @Size(max = 20) String> rowLabels,
        @NotNull @Min(1) @Max(500) Integer seatsPerRow
    ) {
    }

    public record SeatResponse(
        Long id,
        Long venueId,
        String section,
        String rowLabel,
        Integer seatNumber
    ) {
    }

    public record GenerateSeatsResponse(
        Long venueId,
        String section,
        int createdCount,
        List<SeatResponse> seats
    ) {
    }
}
