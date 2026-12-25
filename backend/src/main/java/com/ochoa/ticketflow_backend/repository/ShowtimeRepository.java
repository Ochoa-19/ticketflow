package com.ochoa.ticketflow_backend.repository;

import com.ochoa.ticketflow_backend.domain.Showtime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ShowtimeRepository extends JpaRepository<Showtime, Long> {

    @Query("""
        SELECT s FROM Showtime s
        JOIN FETCH s.event
        JOIN FETCH s.venue
        WHERE s.event.id = :eventId
        ORDER BY s.startsAt ASC
        """)
    List<Showtime> findByEventIdWithDetails(@Param("eventId") Long eventId);

    @Query("""
        SELECT s FROM Showtime s
        JOIN FETCH s.event
        JOIN FETCH s.venue
        WHERE s.id = :id
        """)
    Optional<Showtime> findByIdWithDetails(@Param("id") Long id);
}
