package com.ochoa.ticketflow_backend.controller;

import com.ochoa.ticketflow_backend.domain.EventStatus;
import com.ochoa.ticketflow_backend.dto.EventDtos.*;
import com.ochoa.ticketflow_backend.service.EventService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/events")
public class EventController {

    private final EventService eventService;

    public EventController(EventService eventService) {
        this.eventService = eventService;
    }

    @PostMapping
    public ResponseEntity<EventResponse> createEvent(@Valid @RequestBody CreateEventRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(eventService.createEvent(request));
    }

    @GetMapping
    public List<EventResponse> listEvents(@RequestParam(required = false) EventStatus status) {
        return eventService.listEvents(status);
    }

    @GetMapping("/{eventId}")
    public EventResponse getEvent(@PathVariable Long eventId) {
        return eventService.getEvent(eventId);
    }

    @PatchMapping("/{eventId}/status")
    public EventResponse updateStatus(
        @PathVariable Long eventId,
        @Valid @RequestBody UpdateEventStatusRequest request
    ) {
        return eventService.updateStatus(eventId, request.status());
    }
}
