package com.ochoa.ticketflow_backend.service;

import com.ochoa.ticketflow_backend.domain.Event;
import com.ochoa.ticketflow_backend.domain.EventStatus;
import com.ochoa.ticketflow_backend.dto.EventDtos.*;
import com.ochoa.ticketflow_backend.exception.ResourceNotFoundException;
import com.ochoa.ticketflow_backend.repository.EventRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EventService {

    private final EventRepository eventRepository;

    public EventService(EventRepository eventRepository) {
        this.eventRepository = eventRepository;
    }

    @Transactional
    public EventResponse createEvent(CreateEventRequest request) {
        String description = request.description() == null ? null : request.description().trim();
        Event event = new Event(
            request.title().trim(),
            description,
            request.category().trim()
        );
        return toResponse(eventRepository.save(event));
    }

    @Transactional(readOnly = true)
    public List<EventResponse> listEvents(EventStatus status) {
        List<Event> events = status == null
            ? eventRepository.findAllByOrderByCreatedAtDesc()
            : eventRepository.findByStatusOrderByCreatedAtDesc(status);
        return events.stream()
            .map(this::toResponse)
            .toList();
    }

    @Transactional(readOnly = true)
    public EventResponse getEvent(Long eventId) {
        return toResponse(findEventOrThrow(eventId));
    }

    @Transactional
    public EventResponse updateStatus(Long eventId, EventStatus status) {
        Event event = findEventOrThrow(eventId);
        event.setStatus(status);
        return toResponse(event);
    }

    private Event findEventOrThrow(Long eventId) {
        return eventRepository.findById(eventId)
            .orElseThrow(() -> new ResourceNotFoundException("Evento no encontrado: " + eventId));
    }

    private EventResponse toResponse(Event event) {
        return new EventResponse(
            event.getId(),
            event.getTitle(),
            event.getDescription(),
            event.getCategory(),
            event.getStatus(),
            event.getCreatedAt()
        );
    }
}
