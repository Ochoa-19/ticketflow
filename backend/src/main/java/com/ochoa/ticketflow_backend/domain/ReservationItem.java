package com.ochoa.ticketflow_backend.domain;

import jakarta.persistence.*;

@Entity
@Table(name = "reservation_items")
public class ReservationItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reservation_id", nullable = false)
    private Reservation reservation;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "showtime_seat_id", nullable = false)
    private ShowtimeSeat showtimeSeat;

    @Column(name = "price_cents", nullable = false)
    private Long priceCents;

    @Column(nullable = false)
    private boolean active = true;

    protected ReservationItem() {
    }

    public ReservationItem(Reservation reservation, ShowtimeSeat showtimeSeat, Long priceCents) {
        this.reservation = reservation;
        this.showtimeSeat = showtimeSeat;
        this.priceCents = priceCents;
        this.active = true;
    }

    public void deactivate() {
        this.active = false;
    }

    public Long getId() { return id; }
    public Reservation getReservation() { return reservation; }
    public ShowtimeSeat getShowtimeSeat() { return showtimeSeat; }
    public Long getPriceCents() { return priceCents; }
    public boolean isActive() { return active; }
}
