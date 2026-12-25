package com.ochoa.ticketflow_backend.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "showtimes")
public class Showtime {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false)
    private Event event;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "venue_id", nullable = false)
    private Venue venue;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ShowtimeStatus status = ShowtimeStatus.SCHEDULED;

    protected Showtime() {
    }

    public Showtime(Event event, Venue venue, Instant startsAt, Instant endsAt) {
        this.event = event;
        this.venue = venue;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.status = ShowtimeStatus.SCHEDULED;
    }

    public Long getId() { return id; }
    public Event getEvent() { return event; }
    public Venue getVenue() { return venue; }
    public Instant getStartsAt() { return startsAt; }
    public Instant getEndsAt() { return endsAt; }
    public ShowtimeStatus getStatus() { return status; }

    public void setStatus(ShowtimeStatus status) {
        this.status = status;
    }
}
