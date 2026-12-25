package com.ochoa.ticketflow_backend.repository;

import com.ochoa.ticketflow_backend.domain.Seat;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SeatRepository extends JpaRepository<Seat, Long> {
    List<Seat> findByVenueIdOrderBySectionAscRowLabelAscSeatNumberAsc(Long venueId);

    List<Seat> findByVenueIdAndSectionAndRowLabelIn(Long venueId, String section, Collection<String> rowLabels);
}
