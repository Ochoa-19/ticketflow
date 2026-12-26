package com.ochoa.ticketflow_backend.service;

import com.ochoa.ticketflow_backend.domain.EventStatus;
import com.ochoa.ticketflow_backend.domain.Reservation;
import com.ochoa.ticketflow_backend.domain.ReservationItem;
import com.ochoa.ticketflow_backend.domain.ReservationStatus;
import com.ochoa.ticketflow_backend.domain.SeatStatus;
import com.ochoa.ticketflow_backend.domain.Showtime;
import com.ochoa.ticketflow_backend.domain.ShowtimeSeat;
import com.ochoa.ticketflow_backend.domain.ShowtimeStatus;
import com.ochoa.ticketflow_backend.dto.ReservationDtos.*;
import com.ochoa.ticketflow_backend.exception.BusinessRuleException;
import com.ochoa.ticketflow_backend.exception.ConflictException;
import com.ochoa.ticketflow_backend.exception.ResourceNotFoundException;
import com.ochoa.ticketflow_backend.repository.ReservationItemRepository;
import com.ochoa.ticketflow_backend.repository.ReservationRepository;
import com.ochoa.ticketflow_backend.repository.ShowtimeRepository;
import com.ochoa.ticketflow_backend.repository.ShowtimeSeatRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReservationService {

    private final ShowtimeRepository showtimeRepository;
    private final ShowtimeSeatRepository showtimeSeatRepository;
    private final ReservationRepository reservationRepository;
    private final ReservationItemRepository reservationItemRepository;
    private final SeatHoldRedisStore seatHoldStore;
    private final long holdMinutes;

    public ReservationService(
        ShowtimeRepository showtimeRepository,
        ShowtimeSeatRepository showtimeSeatRepository,
        ReservationRepository reservationRepository,
        ReservationItemRepository reservationItemRepository,
        SeatHoldRedisStore seatHoldStore,
        @Value("${ticketflow.reservation.hold-minutes:10}") long holdMinutes
    ) {
        this.showtimeRepository = showtimeRepository;
        this.showtimeSeatRepository = showtimeSeatRepository;
        this.reservationRepository = reservationRepository;
        this.reservationItemRepository = reservationItemRepository;
        this.seatHoldStore = seatHoldStore;
        this.holdMinutes = holdMinutes;
    }

    @Transactional
    public ReservationCreationResult createReservation(String rawIdempotencyKey, CreateReservationRequest request) {
        String idempotencyKey = normalizeIdempotencyKey(rawIdempotencyKey);
        String customerEmail = request.customerEmail().trim().toLowerCase(Locale.ROOT);
        List<Long> sortedSeatIds = validateAndSortSeatIds(request.showtimeSeatIds());

        // Camino rapido para reintentos con Idempotency-Key ya registrada
        Optional<Reservation> existingBeforeLock = reservationRepository.findByIdempotencyKey(idempotencyKey);
        if (existingBeforeLock.isPresent()) {
            return handleReplay(existingBeforeLock.get(), request.showtimeId(), customerEmail, sortedSeatIds);
        }

        Showtime showtime = showtimeRepository.findByIdWithDetails(request.showtimeId())
            .orElseThrow(() -> new ResourceNotFoundException("Funcion no encontrada: " + request.showtimeId()));
        if (showtime.getEvent().getStatus() == EventStatus.CANCELLED) {
            throw new ConflictException("No se pueden reservar boletos para un evento cancelado");
        }
        if (showtime.getStatus() != ShowtimeStatus.ON_SALE) {
            throw new ConflictException("La funcion no esta disponible para venta en este momento");
        }

        // Capa 1: bloqueo pesimista en orden ascendente para evitar race conditions y deadlocks
        List<ShowtimeSeat> lockedSeats = showtimeSeatRepository.findByIdsForUpdate(sortedSeatIds);
        if (lockedSeats.size() != sortedSeatIds.size()) {
            Set<Long> foundIds = new HashSet<>();
            for (ShowtimeSeat ss : lockedSeats) {
                foundIds.add(ss.getId());
            }
            List<Long> missingIds = sortedSeatIds.stream()
                .filter(id -> !foundIds.contains(id))
                .toList();
            throw new ResourceNotFoundException("Asientos no encontrados: " + missingIds);
        }

        // Re-chequeo tras adquirir los locks (cubre dos peticiones simultaneas con la misma Idempotency-Key)
        Optional<Reservation> existingAfterLock = reservationRepository.findByIdempotencyKey(idempotencyKey);
        if (existingAfterLock.isPresent()) {
            return handleReplay(existingAfterLock.get(), request.showtimeId(), customerEmail, sortedSeatIds);
        }

        for (ShowtimeSeat seat : lockedSeats) {
            if (!seat.getShowtime().getId().equals(showtime.getId())) {
                throw new BusinessRuleException(
                    "El asiento " + seat.getId() + " no pertenece a la funcion " + showtime.getId()
                );
            }
        }

        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        List<Long> expiredSeatIds = new ArrayList<>();
        List<Long> unavailableSeatIds = new ArrayList<>();

        for (ShowtimeSeat seat : lockedSeats) {
            if (seat.getStatus() == SeatStatus.AVAILABLE) {
                continue;
            }
            if (seat.isHoldExpired(now)) {
                expiredSeatIds.add(seat.getId());
            } else {
                unavailableSeatIds.add(seat.getId());
            }
        }

        if (!unavailableSeatIds.isEmpty()) {
            throw new ConflictException(
                "Uno o mas asientos ya no estan disponibles: " + unavailableSeatIds
            );
        }

        // Liberar apartados vencidos antes de insertar nuevos items activos (evita choque con indice unico parcial)
        if (!expiredSeatIds.isEmpty()) {
            List<ReservationItem> expiredItems = reservationItemRepository.findActiveByShowtimeSeatIds(expiredSeatIds);
            Set<Long> expiredReservationIds = new TreeSet<>();
            for (ReservationItem item : expiredItems) {
                item.deactivate();
                expiredReservationIds.add(item.getReservation().getId());
            }
            reservationItemRepository.flush();

            if (!expiredReservationIds.isEmpty()) {
                reservationRepository.markExpiredByIds(
                    expiredReservationIds,
                    ReservationStatus.PENDING,
                    ReservationStatus.EXPIRED,
                    now
                );
            }
        }

        long totalCents = 0L;
        String currency = lockedSeats.getFirst().getCurrency();
        for (ShowtimeSeat seat : lockedSeats) {
            if (!currency.equals(seat.getCurrency())) {
                throw new ConflictException("Todos los asientos de una reserva deben compartir la misma moneda");
            }
            totalCents = Math.addExact(totalCents, seat.getPriceCents());
        }

        Instant expiresAt = now.plus(Duration.ofMinutes(holdMinutes));
        Reservation reservation = reservationRepository.save(
            new Reservation(showtime, customerEmail, totalCents, currency, expiresAt, idempotencyKey, now)
        );

        List<ReservationItem> items = new ArrayList<>(lockedSeats.size());
        for (ShowtimeSeat seat : lockedSeats) {
            seat.hold(expiresAt);
            items.add(new ReservationItem(reservation, seat, seat.getPriceCents()));
        }
        reservationItemRepository.saveAll(items);

        // Cargar detalles de asiento en una sola consulta para evitar N+1
        showtimeSeatRepository.findByIdsWithSeat(sortedSeatIds);

        // Registrar TTL de apartado e indice de expiracion en Redis tras confirmar en PostgreSQL
        seatHoldStore.registerHoldAfterCommit(reservation.getId(), sortedSeatIds, now, expiresAt);

        return new ReservationCreationResult(toResponse(reservation, items), false);
    }

    @Transactional(readOnly = true)
    public ReservationResponse getReservation(Long reservationId) {
        Reservation reservation = reservationRepository.findById(reservationId)
            .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada: " + reservationId));
        List<ReservationItem> items = reservationItemRepository.findByReservationIdWithSeat(reservationId);
        return toResponse(reservation, items);
    }

    @Transactional
    public ReservationResponse confirmReservation(Long reservationId) {
        List<ReservationItem> snapshotItems = loadSnapshotOrThrow(reservationId);
        List<Long> sortedSeatIds = snapshotItems.stream()
            .map(item -> item.getShowtimeSeat().getId())
            .sorted()
            .toList();

        // Orden global de bloqueo: showtime_seats ascendente -> reservation
        showtimeSeatRepository.findByIdsForUpdate(sortedSeatIds);
        Reservation reservation = reservationRepository.findByIdForUpdate(reservationId)
            .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada: " + reservationId));
        List<ReservationItem> items = reservationItemRepository.findByReservationIdWithSeat(reservationId);

        if (reservation.getStatus() == ReservationStatus.CONFIRMED) {
            return toResponse(reservation, items);
        }
        if (reservation.getStatus() != ReservationStatus.PENDING) {
            throw new ConflictException(
                "No se puede confirmar una reserva en estado " + reservation.getStatus()
            );
        }

        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        if (!reservation.getExpiresAt().isAfter(now)) {
            throw new ConflictException("La reserva ha expirado y no puede confirmarse");
        }

        for (ReservationItem item : items) {
            if (!item.isActive() || item.getShowtimeSeat().getStatus() != SeatStatus.HELD) {
                throw new ConflictException("Uno o mas asientos de la reserva ya no estan retenidos");
            }
            item.getShowtimeSeat().confirmSale();
        }
        reservation.confirm(now);
        seatHoldStore.releaseHoldAfterCommit(reservation.getId(), sortedSeatIds);

        return toResponse(reservation, items);
    }

    @Transactional
    public ReservationResponse cancelReservation(Long reservationId) {
        List<ReservationItem> snapshotItems = loadSnapshotOrThrow(reservationId);
        List<Long> sortedSeatIds = snapshotItems.stream()
            .map(item -> item.getShowtimeSeat().getId())
            .sorted()
            .toList();

        // Orden global de bloqueo: showtime_seats ascendente -> reservation
        showtimeSeatRepository.findByIdsForUpdate(sortedSeatIds);
        Reservation reservation = reservationRepository.findByIdForUpdate(reservationId)
            .orElseThrow(() -> new ResourceNotFoundException("Reserva no encontrada: " + reservationId));
        List<ReservationItem> items = reservationItemRepository.findByReservationIdWithSeat(reservationId);

        if (reservation.getStatus() == ReservationStatus.CANCELLED) {
            return toResponse(reservation, items);
        }
        if (reservation.getStatus() != ReservationStatus.PENDING) {
            throw new ConflictException(
                "No se puede cancelar una reserva en estado " + reservation.getStatus()
            );
        }

        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        for (ReservationItem item : items) {
            if (item.isActive()) {
                item.deactivate();
                item.getShowtimeSeat().release();
            }
        }
        reservation.cancel(now);
        seatHoldStore.releaseHoldAfterCommit(reservation.getId(), sortedSeatIds);

        return toResponse(reservation, items);
    }

    @Transactional
    public boolean expireReservation(Long reservationId) {
        if (!reservationRepository.existsById(reservationId)) {
            seatHoldStore.removeFromExpiringIndex(reservationId);
            return false;
        }

        List<ReservationItem> snapshotItems = reservationItemRepository.findByReservationIdWithSeat(reservationId);
        List<Long> sortedSeatIds = snapshotItems.stream()
            .map(item -> item.getShowtimeSeat().getId())
            .sorted()
            .toList();

        // Orden global de bloqueo: showtime_seats ascendente -> reservation
        if (!sortedSeatIds.isEmpty()) {
            showtimeSeatRepository.findByIdsForUpdate(sortedSeatIds);
        }

        Optional<Reservation> maybeReservation = reservationRepository.findByIdForUpdate(reservationId);
        if (maybeReservation.isEmpty()) {
            seatHoldStore.removeFromExpiringIndex(reservationId);
            return false;
        }

        Reservation reservation = maybeReservation.get();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

        if (reservation.getStatus() != ReservationStatus.PENDING) {
            seatHoldStore.releaseHoldAfterCommit(reservation.getId(), sortedSeatIds);
            return false;
        }
        if (reservation.getExpiresAt().isAfter(now)) {
            return false;
        }

        List<ReservationItem> items = reservationItemRepository.findByReservationIdWithSeat(reservationId);
        for (ReservationItem item : items) {
            if (item.isActive()) {
                item.deactivate();
                ShowtimeSeat seat = item.getShowtimeSeat();
                if (seat.getStatus() == SeatStatus.HELD) {
                    seat.release();
                }
            }
        }
        reservation.expire(now);
        seatHoldStore.releaseHoldAfterCommit(reservation.getId(), sortedSeatIds);
        return true;
    }

    private List<ReservationItem> loadSnapshotOrThrow(Long reservationId) {
        if (!reservationRepository.existsById(reservationId)) {
            throw new ResourceNotFoundException("Reserva no encontrada: " + reservationId);
        }
        return reservationItemRepository.findByReservationIdWithSeat(reservationId);
    }

    private ReservationCreationResult handleReplay(
        Reservation existing,
        Long showtimeId,
        String customerEmail,
        List<Long> sortedSeatIds
    ) {
        List<ReservationItem> existingItems = reservationItemRepository.findByReservationIdWithSeat(existing.getId());
        List<Long> existingSeatIds = existingItems.stream()
            .map(item -> item.getShowtimeSeat().getId())
            .sorted()
            .toList();

        boolean samePayload = existing.getShowtime().getId().equals(showtimeId)
            && existing.getCustomerEmail().equalsIgnoreCase(customerEmail)
            && existingSeatIds.equals(sortedSeatIds);

        if (!samePayload) {
            throw new ConflictException(
                "La Idempotency-Key ya fue utilizada con una solicitud diferente"
            );
        }
        return new ReservationCreationResult(toResponse(existing, existingItems), true);
    }

    private String normalizeIdempotencyKey(String rawKey) {
        String key = rawKey == null ? "" : rawKey.trim();
        if (key.isEmpty()) {
            throw new BusinessRuleException("El header Idempotency-Key no puede estar vacio");
        }
        if (key.length() > 100) {
            throw new BusinessRuleException("El header Idempotency-Key no debe exceder 100 caracteres");
        }
        return key;
    }

    private List<Long> validateAndSortSeatIds(List<Long> rawSeatIds) {
        Set<Long> unique = new TreeSet<>();
        for (Long id : rawSeatIds) {
            if (!unique.add(id)) {
                throw new BusinessRuleException("La solicitud contiene el asiento duplicado: " + id);
            }
        }
        return new ArrayList<>(unique);
    }

    private ReservationResponse toResponse(Reservation reservation, List<ReservationItem> items) {
        List<ReservationItemResponse> itemResponses = items.stream()
            .map(item -> {
                ShowtimeSeat ss = item.getShowtimeSeat();
                return new ReservationItemResponse(
                    ss.getId(),
                    ss.getSeat().getSection(),
                    ss.getSeat().getRowLabel(),
                    ss.getSeat().getSeatNumber(),
                    item.getPriceCents(),
                    item.isActive()
                );
            })
            .toList();

        return new ReservationResponse(
            reservation.getId(),
            reservation.getShowtime().getId(),
            reservation.getCustomerEmail(),
            reservation.getStatus(),
            reservation.getTotalCents(),
            reservation.getCurrency(),
            reservation.getExpiresAt(),
            reservation.getIdempotencyKey(),
            reservation.getCreatedAt(),
            reservation.getUpdatedAt(),
            itemResponses
        );
    }
}
