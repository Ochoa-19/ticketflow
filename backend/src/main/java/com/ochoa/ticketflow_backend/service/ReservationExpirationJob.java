package com.ochoa.ticketflow_backend.service;

import com.ochoa.ticketflow_backend.repository.ReservationRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
    name = "ticketflow.reservation.expiration-job.enabled",
    havingValue = "true",
    matchIfMissing = true
)
public class ReservationExpirationJob {

    private static final Logger log = LoggerFactory.getLogger(ReservationExpirationJob.class);

    private final SeatHoldRedisStore seatHoldStore;
    private final ReservationRepository reservationRepository;
    private final ReservationService reservationService;
    private final int batchSize;

    public ReservationExpirationJob(
        SeatHoldRedisStore seatHoldStore,
        ReservationRepository reservationRepository,
        ReservationService reservationService,
        @Value("${ticketflow.reservation.expiration-job.batch-size:100}") int batchSize
    ) {
        this.seatHoldStore = seatHoldStore;
        this.reservationRepository = reservationRepository;
        this.reservationService = reservationService;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${ticketflow.reservation.expiration-job.fixed-delay-ms:15000}")
    public void releaseExpiredReservations() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Set<Long> candidateIds = new LinkedHashSet<>();

        // Camino rapido: indice de vencimiento en Redis ZSET
        candidateIds.addAll(seatHoldStore.findExpiredReservationIds(now, batchSize));

        // Red de seguridad: PostgreSQL como fuente de verdad ante reinicio o fallo de Redis
        candidateIds.addAll(reservationRepository.findExpiredPendingIds(now, batchSize));

        if (candidateIds.isEmpty()) {
            return;
        }

        int releasedCount = 0;
        for (Long reservationId : candidateIds) {
            try {
                if (reservationService.expireReservation(reservationId)) {
                    releasedCount++;
                }
            } catch (RuntimeException ex) {
                log.warn("Error liberando reserva vencida id={}: {}", reservationId, ex.getMessage());
            }
        }

        if (releasedCount > 0) {
            log.info("Reservas vencidas liberadas: {} (candidatas revisadas: {})", releasedCount, candidateIds.size());
        }
    }
}
