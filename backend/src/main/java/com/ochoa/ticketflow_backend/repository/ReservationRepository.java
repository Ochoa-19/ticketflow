package com.ochoa.ticketflow_backend.repository;

import com.ochoa.ticketflow_backend.domain.Reservation;
import com.ochoa.ticketflow_backend.domain.ReservationStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    Optional<Reservation> findByIdempotencyKey(String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Reservation r WHERE r.id = :id")
    Optional<Reservation> findByIdForUpdate(@Param("id") Long id);

    @Query(value = """
        SELECT r.id
        FROM reservations r
        WHERE r.status = 'PENDING'
          AND r.expires_at <= :now
        ORDER BY r.expires_at ASC, r.id ASC
        LIMIT :limit
        """, nativeQuery = true)
    List<Long> findExpiredPendingIds(@Param("now") Instant now, @Param("limit") int limit);

    @Modifying(clearAutomatically = false, flushAutomatically = true)
    @Query("""
        UPDATE Reservation r
        SET r.status = :expiredStatus, r.updatedAt = :now
        WHERE r.id IN :ids
          AND r.status = :pendingStatus
          AND NOT EXISTS (
              SELECT ri.id FROM ReservationItem ri
              WHERE ri.reservation.id = r.id AND ri.active = TRUE
          )
        """)
    int markExpiredByIds(
        @Param("ids") Collection<Long> ids,
        @Param("pendingStatus") ReservationStatus pendingStatus,
        @Param("expiredStatus") ReservationStatus expiredStatus,
        @Param("now") Instant now
    );
}
