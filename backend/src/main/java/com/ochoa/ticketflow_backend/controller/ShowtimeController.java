package com.ochoa.ticketflow_backend.controller;

import com.ochoa.ticketflow_backend.domain.SeatStatus;
import com.ochoa.ticketflow_backend.dto.ShowtimeDtos.*;
import com.ochoa.ticketflow_backend.service.ShowtimeService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class ShowtimeController {

    private final ShowtimeService showtimeService;

    public ShowtimeController(ShowtimeService showtimeService) {
        this.showtimeService = showtimeService;
    }

    @PostMapping("/events/{eventId}/showtimes")
    public ResponseEntity<ShowtimeResponse> createShowtime(
        @PathVariable Long eventId,
        @Valid @RequestBody CreateShowtimeRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(showtimeService.createShowtime(eventId, request));
    }

    @GetMapping("/events/{eventId}/showtimes")
    public List<ShowtimeResponse> listShowtimesByEvent(@PathVariable Long eventId) {
        return showtimeService.listShowtimesByEvent(eventId);
    }

    @GetMapping("/showtimes/{showtimeId}")
    public ShowtimeResponse getShowtime(@PathVariable Long showtimeId) {
        return showtimeService.getShowtime(showtimeId);
    }

    @PatchMapping("/showtimes/{showtimeId}/status")
    public ShowtimeResponse updateStatus(
        @PathVariable Long showtimeId,
        @Valid @RequestBody UpdateShowtimeStatusRequest request
    ) {
        return showtimeService.updateStatus(showtimeId, request.status());
    }

    @GetMapping("/showtimes/{showtimeId}/seats")
    public List<ShowtimeSeatResponse> listShowtimeSeats(
        @PathVariable Long showtimeId,
        @RequestParam(required = false) SeatStatus status
    ) {
        return showtimeService.listShowtimeSeats(showtimeId, status);
    }
}
