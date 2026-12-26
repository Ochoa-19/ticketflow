package com.ochoa.ticketflow_backend.service;

import com.ochoa.ticketflow_backend.domain.Event;
import com.ochoa.ticketflow_backend.domain.EventStatus;
import com.ochoa.ticketflow_backend.dto.EventDtos.*;
import com.ochoa.ticketflow_backend.exception.ResourceNotFoundException;
import com.ochoa.ticketflow_backend.repository.EventRepository;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;

@Service
public class EventService {

    private static final String KEY_ALL = "ticketflow:events:all";
    private static final TypeReference<List<EventResponse>> EVENT_LIST_TYPE = new TypeReference<>() {};

    private final EventRepository eventRepository;
    private final CatalogCacheService cacheService;
    private final Duration eventsTtl;

    public EventService(
        EventRepository eventRepository,
        CatalogCacheService cacheService,
        @Value("${ticketflow.cache.events-ttl-seconds:60}") long eventsTtlSeconds
    ) {
        this.eventRepository = eventRepository;
        this.cacheService = cacheService;
        this.eventsTtl = Duration.ofSeconds(eventsTtlSeconds);
    }

    @Transactional
    public EventResponse createEvent(CreateEventRequest request) {
        String description = request.description() == null ? null : request.description().trim();
        Event event = new Event(
            request.title().trim(),
            description,
            request.category().trim()
        );
        EventResponse response = toResponse(eventRepository.save(event));
        cacheService.evictAfterCommit(List.of(KEY_ALL, keyByStatus(EventStatus.DRAFT)));
        return response;
    }

    @Transactional(readOnly = true)
    public List<EventResponse> listEvents(EventStatus status) {
        String cacheKey = status == null ? KEY_ALL : keyByStatus(status);
        return cacheService.get(cacheKey, EVENT_LIST_TYPE)
            .orElseGet(() -> {
                List<Event> events = status == null
                    ? eventRepository.findAllByOrderByCreatedAtDesc()
                    : eventRepository.findByStatusOrderByCreatedAtDesc(status);
                List<EventResponse> response = events.stream()
                    .map(this::toResponse)
                    .toList();
                cacheService.put(cacheKey, response, eventsTtl);
                return response;
            });
    }

    @Transactional(readOnly = true)
    public EventResponse getEvent(Long eventId) {
        String cacheKey = keyById(eventId);
        return cacheService.get(cacheKey, EventResponse.class)
            .orElseGet(() -> {
                EventResponse response = toResponse(findEventOrThrow(eventId));
                cacheService.put(cacheKey, response, eventsTtl);
                return response;
            });
    }

    @Transactional
    public EventResponse updateStatus(Long eventId, EventStatus status) {
        Event event = findEventOrThrow(eventId);
        EventStatus previousStatus = event.getStatus();
        event.setStatus(status);
        EventResponse response = toResponse(event);

        cacheService.evictAfterCommit(List.of(
            keyById(eventId),
            KEY_ALL,
            keyByStatus(previousStatus),
            keyByStatus(status)
        ));
        return response;
    }

    private Event findEventOrThrow(Long eventId) {
        return eventRepository.findById(eventId)
            .orElseThrow(() -> new ResourceNotFoundException("Evento no encontrado: " + eventId));
    }

    private String keyById(Long eventId) {
        return "ticketflow:events:id:" + eventId;
    }

    private String keyByStatus(EventStatus status) {
        return "ticketflow:events:status:" + status.name();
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
