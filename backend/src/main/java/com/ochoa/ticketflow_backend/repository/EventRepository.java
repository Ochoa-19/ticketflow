package com.ochoa.ticketflow_backend.repository;

import com.ochoa.ticketflow_backend.domain.Event;
import com.ochoa.ticketflow_backend.domain.EventStatus;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EventRepository extends JpaRepository<Event, Long> {
    List<Event> findByStatusOrderByCreatedAtDesc(EventStatus status);

    List<Event> findAllByOrderByCreatedAtDesc();
}
