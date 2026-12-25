package com.ochoa.ticketflow_backend.service;

import com.ochoa.ticketflow_backend.domain.Event;
import com.ochoa.ticketflow_backend.domain.EventStatus;
import com.ochoa.ticketflow_backend.domain.Seat;
import com.ochoa.ticketflow_backend.domain.SeatStatus;
import com.ochoa.ticketflow_backend.domain.Showtime;
import com.ochoa.ticketflow_backend.domain.ShowtimeSeat;
import com.ochoa.ticketflow_backend.domain.ShowtimeStatus;
import com.ochoa.ticketflow_backend.domain.Venue;
import com.ochoa.ticketflow_backend.dto.ShowtimeDtos.*;
import com.ochoa.ticketflow_backend.exception.BusinessRuleException;
import com.ochoa.ticketflow_backend.exception.ConflictException;
import com.ochoa.ticketflow_backend.exception.ResourceNotFoundException;
import com.ochoa.ticketflow_backend.repository.EventRepository;
import com.ochoa.ticketflow_backend.repository.SeatRepository;
import com.ochoa.ticketflow_backend.repository.ShowtimeRepository;
import com.ochoa.ticketflow_backend.repository.ShowtimeSeatRepository;
import com.ochoa.ticketflow_backend.repository.VenueRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ShowtimeService {

    private final EventRepository eventRepository;
    private final VenueRepository venueRepository;
    private final SeatRepository seatRepository;
    private final ShowtimeRepository showtimeRepository;
    private final ShowtimeSeatRepository showtimeSeatRepository;

    public ShowtimeService(
        EventRepository eventRepository,
        VenueRepository venueRepository,
        SeatRepository seatRepository,
        ShowtimeRepository showtimeRepository,
        ShowtimeSeatRepository showtimeSeatRepository
    ) {
        this.eventRepository = eventRepository;
        this.venueRepository = venueRepository;
        this.seatRepository = seatRepository;
        this.showtimeRepository = showtimeRepository;
        this.showtimeSeatRepository = showtimeSeatRepository;
    }

    @Transactional
    public ShowtimeResponse createShowtime(Long eventId, CreateShowtimeRequest request) {
        Event event = eventRepository.findById(eventId)
            .orElseThrow(() -> new ResourceNotFoundException("Evento no encontrado: " + eventId));
        if (event.getStatus() == EventStatus.CANCELLED) {
            throw new ConflictException("No se pueden crear funciones para un evento cancelado");
        }

        Venue venue = venueRepository.findById(request.venueId())
            .orElseThrow(() -> new ResourceNotFoundException("Recinto no encontrado: " + request.venueId()));

        if (!request.endsAt().isAfter(request.startsAt())) {
            throw new BusinessRuleException("endsAt debe ser posterior a startsAt");
        }

        String currency = request.currency() == null ? "MXN" : request.currency();
        Map<String, Long> sectionPrices = normalizeSectionPrices(request.sectionPrices());

        List<Seat> physicalSeats = seatRepository.findByVenueIdOrderBySectionAscRowLabelAscSeatNumberAsc(venue.getId());
        if (physicalSeats.isEmpty()) {
            throw new BusinessRuleException(
                "El recinto no tiene asientos configurados; genera asientos antes de crear la funcion"
            );
        }

        Showtime showtime = showtimeRepository.save(
            new Showtime(event, venue, request.startsAt(), request.endsAt())
        );

        List<ShowtimeSeat> showtimeSeats = new ArrayList<>(physicalSeats.size());
        for (Seat seat : physicalSeats) {
            Long price = sectionPrices.getOrDefault(seat.getSection(), request.defaultPriceCents());
            showtimeSeats.add(new ShowtimeSeat(showtime, seat, price, currency));
        }
        showtimeSeatRepository.saveAll(showtimeSeats);

        return toResponse(showtime, showtimeSeats.size());
    }

    @Transactional(readOnly = true)
    public List<ShowtimeResponse> listShowtimesByEvent(Long eventId) {
        if (!eventRepository.existsById(eventId)) {
            throw new ResourceNotFoundException("Evento no encontrado: " + eventId);
        }

        Map<Long, Long> seatCounts = new HashMap<>();
        for (Object[] row : showtimeSeatRepository.countSeatsByShowtimeForEvent(eventId)) {
            seatCounts.put((Long) row[0], (Long) row[1]);
        }

        return showtimeRepository.findByEventIdWithDetails(eventId).stream()
            .map(st -> toResponse(st, seatCounts.getOrDefault(st.getId(), 0L)))
            .toList();
    }

    @Transactional(readOnly = true)
    public ShowtimeResponse getShowtime(Long showtimeId) {
        Showtime showtime = showtimeRepository.findByIdWithDetails(showtimeId)
            .orElseThrow(() -> new ResourceNotFoundException("Funcion no encontrada: " + showtimeId));
        return toResponse(showtime, showtimeSeatRepository.countByShowtimeId(showtimeId));
    }

    @Transactional
    public ShowtimeResponse updateStatus(Long showtimeId, ShowtimeStatus status) {
        Showtime showtime = showtimeRepository.findByIdWithDetails(showtimeId)
            .orElseThrow(() -> new ResourceNotFoundException("Funcion no encontrada: " + showtimeId));
        showtime.setStatus(status);
        return toResponse(showtime, showtimeSeatRepository.countByShowtimeId(showtimeId));
    }

    @Transactional(readOnly = true)
    public List<ShowtimeSeatResponse> listShowtimeSeats(Long showtimeId, SeatStatus status) {
        if (!showtimeRepository.existsById(showtimeId)) {
            throw new ResourceNotFoundException("Funcion no encontrada: " + showtimeId);
        }

        List<ShowtimeSeat> seats = status == null
            ? showtimeSeatRepository.findByShowtimeIdWithSeat(showtimeId)
            : showtimeSeatRepository.findByShowtimeIdAndStatusWithSeat(showtimeId, status);

        return seats.stream()
            .map(ss -> new ShowtimeSeatResponse(
                ss.getId(),
                ss.getSeat().getId(),
                ss.getSeat().getSection(),
                ss.getSeat().getRowLabel(),
                ss.getSeat().getSeatNumber(),
                ss.getPriceCents(),
                ss.getCurrency(),
                ss.getStatus(),
                ss.getHoldExpiresAt()
            ))
            .toList();
    }

    private Map<String, Long> normalizeSectionPrices(Map<String, Long> raw) {
        Map<String, Long> normalized = new HashMap<>();
        if (raw == null) {
            return normalized;
        }
        for (Map.Entry<String, Long> entry : raw.entrySet()) {
            String section = entry.getKey() == null ? "" : entry.getKey().trim();
            Long price = entry.getValue();
            if (section.isEmpty()) {
                throw new BusinessRuleException("Los nombres de seccion en sectionPrices no pueden estar vacios");
            }
            if (price == null || price <= 0) {
                throw new BusinessRuleException("El precio de la seccion '" + section + "' debe ser mayor a 0");
            }
            normalized.put(section, price);
        }
        return normalized;
    }

    private ShowtimeResponse toResponse(Showtime showtime, long totalSeats) {
        return new ShowtimeResponse(
            showtime.getId(),
            showtime.getEvent().getId(),
            showtime.getEvent().getTitle(),
            showtime.getVenue().getId(),
            showtime.getVenue().getName(),
            showtime.getStartsAt(),
            showtime.getEndsAt(),
            showtime.getStatus(),
            totalSeats
        );
    }
}
