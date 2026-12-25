package com.ochoa.ticketflow_backend.domain;

import jakarta.persistence.*;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "showtime_seats")
public class ShowtimeSeat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "showtime_id", nullable = false)
    private Showtime showtime;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "seat_id", nullable = false)
    private Seat seat;

    @Column(name = "price_cents", nullable = false)
    private Long priceCents;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3, columnDefinition = "CHAR(3)")
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SeatStatus status = SeatStatus.AVAILABLE;

    @Column(name = "hold_expires_at")
    private Instant holdExpiresAt;

    @Version
    @Column(nullable = false)
    private Long version = 0L;

    protected ShowtimeSeat() {
    }

    public ShowtimeSeat(Showtime showtime, Seat seat, Long priceCents, String currency) {
        this.showtime = showtime;
        this.seat = seat;
        this.priceCents = priceCents;
        this.currency = currency;
        this.status = SeatStatus.AVAILABLE;
    }

    public boolean isHoldExpired(Instant now) {
        return this.status == SeatStatus.HELD
            && this.holdExpiresAt != null
            && !this.holdExpiresAt.isAfter(now);
    }

    public void hold(Instant expiresAt) {
        this.status = SeatStatus.HELD;
        this.holdExpiresAt = expiresAt;
    }

    public void confirmSale() {
        this.status = SeatStatus.SOLD;
        this.holdExpiresAt = null;
    }

    public void release() {
        this.status = SeatStatus.AVAILABLE;
        this.holdExpiresAt = null;
    }

    public Long getId() { return id; }
    public Showtime getShowtime() { return showtime; }
    public Seat getSeat() { return seat; }
    public Long getPriceCents() { return priceCents; }
    public String getCurrency() { return currency; }
    public SeatStatus getStatus() { return status; }
    public Instant getHoldExpiresAt() { return holdExpiresAt; }
    public Long getVersion() { return version; }
}
