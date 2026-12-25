package com.ochoa.ticketflow_backend.service;

import com.ochoa.ticketflow_backend.domain.Seat;
import com.ochoa.ticketflow_backend.domain.Venue;
import com.ochoa.ticketflow_backend.dto.VenueDtos.*;
import com.ochoa.ticketflow_backend.exception.BusinessRuleException;
import com.ochoa.ticketflow_backend.exception.ConflictException;
import com.ochoa.ticketflow_backend.exception.ResourceNotFoundException;
import com.ochoa.ticketflow_backend.repository.SeatRepository;
import com.ochoa.ticketflow_backend.repository.VenueRepository;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VenueService {

    private final VenueRepository venueRepository;
    private final SeatRepository seatRepository;

    public VenueService(VenueRepository venueRepository, SeatRepository seatRepository) {
        this.venueRepository = venueRepository;
        this.seatRepository = seatRepository;
    }

    @Transactional
    public VenueResponse createVenue(CreateVenueRequest request) {
        Venue venue = new Venue(
            request.name().trim(),
            request.city().trim(),
            request.address().trim()
        );
        return toResponse(venueRepository.save(venue));
    }

    @Transactional(readOnly = true)
    public List<VenueResponse> listVenues() {
        return venueRepository.findAll().stream()
            .map(this::toResponse)
            .toList();
    }

    @Transactional(readOnly = true)
    public VenueResponse getVenue(Long venueId) {
        return toResponse(findVenueOrThrow(venueId));
    }

    @Transactional
    public GenerateSeatsResponse generateSeats(Long venueId, GenerateSeatsRequest request) {
        Venue venue = findVenueOrThrow(venueId);
        String section = request.section().trim();

        Set<String> normalizedRows = new LinkedHashSet<>();
        for (String rawRow : request.rowLabels()) {
            String row = rawRow.trim();
            if (!normalizedRows.add(row)) {
                throw new BusinessRuleException("Fila duplicada en la solicitud: " + row);
            }
        }

        List<Seat> existingSeats = seatRepository.findByVenueIdAndSectionAndRowLabelIn(
            venueId, section, normalizedRows
        );
        Set<String> existingKeys = new HashSet<>();
        for (Seat seat : existingSeats) {
            existingKeys.add(seat.getRowLabel() + ":" + seat.getSeatNumber());
        }

        List<Seat> toCreate = new ArrayList<>();
        for (String row : normalizedRows) {
            for (int num = 1; num <= request.seatsPerRow(); num++) {
                if (existingKeys.contains(row + ":" + num)) {
                    throw new ConflictException(
                        "Ya existe el asiento " + section + " " + row + "-" + num + " en este recinto"
                    );
                }
                toCreate.add(new Seat(venue, section, row, num));
            }
        }

        List<Seat> saved = seatRepository.saveAll(toCreate);
        List<SeatResponse> seatResponses = saved.stream()
            .map(this::toSeatResponse)
            .toList();

        return new GenerateSeatsResponse(venueId, section, seatResponses.size(), seatResponses);
    }

    @Transactional(readOnly = true)
    public List<SeatResponse> listSeats(Long venueId) {
        findVenueOrThrow(venueId);
        return seatRepository.findByVenueIdOrderBySectionAscRowLabelAscSeatNumberAsc(venueId).stream()
            .map(this::toSeatResponse)
            .toList();
    }

    private Venue findVenueOrThrow(Long venueId) {
        return venueRepository.findById(venueId)
            .orElseThrow(() -> new ResourceNotFoundException("Recinto no encontrado: " + venueId));
    }

    private VenueResponse toResponse(Venue venue) {
        return new VenueResponse(
            venue.getId(),
            venue.getName(),
            venue.getCity(),
            venue.getAddress(),
            venue.getCreatedAt()
        );
    }

    private SeatResponse toSeatResponse(Seat seat) {
        return new SeatResponse(
            seat.getId(),
            seat.getVenue().getId(),
            seat.getSection(),
            seat.getRowLabel(),
            seat.getSeatNumber()
        );
    }
}
