package com.ochoa.ticketflow_backend.controller;

import com.ochoa.ticketflow_backend.dto.VenueDtos.*;
import com.ochoa.ticketflow_backend.service.VenueService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/venues")
public class VenueController {

    private final VenueService venueService;

    public VenueController(VenueService venueService) {
        this.venueService = venueService;
    }

    @PostMapping
    public ResponseEntity<VenueResponse> createVenue(@Valid @RequestBody CreateVenueRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(venueService.createVenue(request));
    }

    @GetMapping
    public List<VenueResponse> listVenues() {
        return venueService.listVenues();
    }

    @GetMapping("/{venueId}")
    public VenueResponse getVenue(@PathVariable Long venueId) {
        return venueService.getVenue(venueId);
    }

    @PostMapping("/{venueId}/seats/generate")
    public ResponseEntity<GenerateSeatsResponse> generateSeats(
        @PathVariable Long venueId,
        @Valid @RequestBody GenerateSeatsRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(venueService.generateSeats(venueId, request));
    }

    @GetMapping("/{venueId}/seats")
    public List<SeatResponse> listSeats(@PathVariable Long venueId) {
        return venueService.listSeats(venueId);
    }
}
