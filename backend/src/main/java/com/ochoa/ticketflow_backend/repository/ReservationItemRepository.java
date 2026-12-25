package com.ochoa.ticketflow_backend.repository;

import com.ochoa.ticketflow_backend.domain.ReservationItem;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReservationItemRepository extends JpaRepository<ReservationItem, Long> {

    @Query("""
        SELECT ri FROM ReservationItem ri
        JOIN FETCH ri.showtimeSeat ss
        JOIN FETCH ss.seat s
        WHERE ri.reservation.id = :reservationId
        ORDER BY ss.id ASC
        """)
    List<ReservationItem> findByReservationIdWithSeat(@Param("reservationId") Long reservationId);

    @Query("""
        SELECT ri FROM ReservationItem ri
        WHERE ri.showtimeSeat.id IN :showtimeSeatIds
          AND ri.active = TRUE
        ORDER BY ri.reservation.id ASC, ri.id ASC
        """)
    List<ReservationItem> findActiveByShowtimeSeatIds(@Param("showtimeSeatIds") Collection<Long> showtimeSeatIds);
}
