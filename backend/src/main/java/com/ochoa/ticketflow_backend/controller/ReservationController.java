package com.ochoa.ticketflow_backend.controller;

import com.ochoa.ticketflow_backend.dto.ReservationDtos.*;
import com.ochoa.ticketflow_backend.service.ReservationService;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/reservations")
public class ReservationController {

    private final ReservationService reservationService;

    public ReservationController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    @PostMapping
    public ResponseEntity<ReservationResponse> createReservation(
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @Valid @RequestBody CreateReservationRequest request
    ) {
        ReservationCreationResult result = reservationService.createReservation(idempotencyKey, request);
        ReservationResponse body = result.reservation();

        if (result.replayed()) {
            return ResponseEntity.ok()
                .header("X-Idempotent-Replay", "true")
                .body(body);
        }

        return ResponseEntity.status(HttpStatus.CREATED)
            .location(URI.create("/api/v1/reservations/" + body.id()))
            .body(body);
    }

    @GetMapping("/{reservationId}")
    public ReservationResponse getReservation(@PathVariable Long reservationId) {
        return reservationService.getReservation(reservationId);
    }

    @PostMapping("/{reservationId}/confirm")
    public ReservationResponse confirmReservation(@PathVariable Long reservationId) {
        return reservationService.confirmReservation(reservationId);
    }

    @PostMapping("/{reservationId}/cancel")
    public ReservationResponse cancelReservation(@PathVariable Long reservationId) {
        return reservationService.cancelReservation(reservationId);
    }
}
