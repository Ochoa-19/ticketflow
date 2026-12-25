package com.ochoa.ticketflow_backend.repository;

import com.ochoa.ticketflow_backend.domain.Venue;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VenueRepository extends JpaRepository<Venue, Long> {
}
