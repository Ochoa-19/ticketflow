package com.ochoa.ticketflow_backend.repository;

import com.ochoa.ticketflow_backend.domain.SeatStatus;
import com.ochoa.ticketflow_backend.domain.ShowtimeSeat;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ShowtimeSeatRepository extends JpaRepository<ShowtimeSeat, Long> {

    @Query("""
        SELECT ss FROM ShowtimeSeat ss
        JOIN FETCH ss.seat s
        WHERE ss.showtime.id = :showtimeId
        ORDER BY s.section, s.rowLabel, s.seatNumber
        """)
    List<ShowtimeSeat> findByShowtimeIdWithSeat(@Param("showtimeId") Long showtimeId);

    @Query("""
        SELECT ss FROM ShowtimeSeat ss
        JOIN FETCH ss.seat s
        WHERE ss.showtime.id = :showtimeId AND ss.status = :status
        ORDER BY s.section, s.rowLabel, s.seatNumber
        """)
    List<ShowtimeSeat> findByShowtimeIdAndStatusWithSeat(
        @Param("showtimeId") Long showtimeId,
        @Param("status") SeatStatus status
    );

    @Query("""
        SELECT ss.showtime.id, COUNT(ss)
        FROM ShowtimeSeat ss
        WHERE ss.showtime.event.id = :eventId
        GROUP BY ss.showtime.id
        """)
    List<Object[]> countSeatsByShowtimeForEvent(@Param("eventId") Long eventId);

    long countByShowtimeId(Long showtimeId);
}
