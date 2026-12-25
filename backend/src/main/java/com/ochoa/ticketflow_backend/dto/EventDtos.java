package com.ochoa.ticketflow_backend.dto;

import com.ochoa.ticketflow_backend.domain.EventStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class EventDtos {

    private EventDtos() {
    }

    public record CreateEventRequest(
        @NotBlank @Size(max = 180) String title,
        String description,
        @NotBlank @Size(max = 80) String category
    ) {
    }

    public record UpdateEventStatusRequest(
        @NotNull EventStatus status
    ) {
    }

    public record EventResponse(
        Long id,
        String title,
        String description,
        String category,
        EventStatus status,
        Instant createdAt
    ) {
    }
}
