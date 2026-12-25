package com.ochoa.ticketflow_backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ochoa.ticketflow_backend.domain.EventStatus;
import com.ochoa.ticketflow_backend.domain.ReservationStatus;
import com.ochoa.ticketflow_backend.domain.SeatStatus;
import com.ochoa.ticketflow_backend.domain.ShowtimeStatus;
import com.ochoa.ticketflow_backend.dto.EventDtos.CreateEventRequest;
import com.ochoa.ticketflow_backend.dto.ReservationDtos.CreateReservationRequest;
import com.ochoa.ticketflow_backend.dto.ReservationDtos.ReservationResponse;
import com.ochoa.ticketflow_backend.dto.ShowtimeDtos.CreateShowtimeRequest;
import com.ochoa.ticketflow_backend.dto.ShowtimeDtos.ShowtimeSeatResponse;
import com.ochoa.ticketflow_backend.dto.VenueDtos.CreateVenueRequest;
import com.ochoa.ticketflow_backend.dto.VenueDtos.GenerateSeatsRequest;
import com.ochoa.ticketflow_backend.service.EventService;
import com.ochoa.ticketflow_backend.service.ShowtimeService;
import com.ochoa.ticketflow_backend.service.VenueService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReservationConcurrencyIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private VenueService venueService;

    @Autowired
    private EventService eventService;

    @Autowired
    private ShowtimeService showtimeService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private RestClient restClient;

    @BeforeEach
    void setUp() {
        this.restClient = RestClient.create("http://localhost:" + port);
    }

    @Test
    void concurrentRequestsOnSameSeat_allowExactlyOneReservationAndReturn409ForOthers() throws Exception {
        TestShowtime fixture = createOnSaleShowtime(1);
        Long seatId = fixture.seatIds().getFirst();
        int threads = 20;

        List<HttpCallResult> results = runConcurrently(threads, i -> postReservation(
            "race-seat-" + UUID.randomUUID(),
            new CreateReservationRequest(fixture.showtimeId(), "user" + i + "@test.com", List.of(seatId))
        ));

        long created = results.stream().filter(r -> r.status() == 201).count();
        long conflicts = results.stream().filter(r -> r.status() == 409).count();

        assertThat(created).isEqualTo(1);
        assertThat(conflicts).isEqualTo(threads - 1);

        Integer activeItems = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM reservation_items WHERE showtime_seat_id = ? AND active = TRUE",
            Integer.class,
            seatId
        );
        String seatStatus = jdbcTemplate.queryForObject(
            "SELECT status FROM showtime_seats WHERE id = ?",
            String.class,
            seatId
        );

        assertThat(activeItems).isEqualTo(1);
        assertThat(seatStatus).isEqualTo("HELD");
    }

    @Test
    void reverseOrderSeatRequests_preventDeadlocksAndStayAtomic() throws Exception {
        TestShowtime fixture = createOnSaleShowtime(2);
        Long seatA = fixture.seatIds().get(0);
        Long seatB = fixture.seatIds().get(1);
        int threads = 10;

        List<HttpCallResult> results = runConcurrently(threads, i -> {
            List<Long> order = (i % 2 == 0) ? List.of(seatA, seatB) : List.of(seatB, seatA);
            return postReservation(
                "deadlock-test-" + UUID.randomUUID(),
                new CreateReservationRequest(fixture.showtimeId(), "buyer" + i + "@test.com", order)
            );
        });

        List<HttpCallResult> winners = results.stream().filter(r -> r.status() == 201).toList();
        long conflicts = results.stream().filter(r -> r.status() == 409).count();

        assertThat(winners).hasSize(1);
        assertThat(conflicts).isEqualTo(threads - 1);

        Long winnerId = winners.getFirst().reservationId();
        List<Long> activeReservationIds = jdbcTemplate.queryForList(
            "SELECT reservation_id FROM reservation_items WHERE active = TRUE AND showtime_seat_id IN (?, ?)",
            Long.class,
            seatA,
            seatB
        );
        assertThat(activeReservationIds).containsExactly(winnerId, winnerId);
    }

    @Test
    void idempotencyKey_replaysSameReservationUnderConcurrencyAndRejectsDifferentPayload() throws Exception {
        TestShowtime fixture = createOnSaleShowtime(2);
        String sharedKey = "idem-" + UUID.randomUUID();
        CreateReservationRequest payload = new CreateReservationRequest(
            fixture.showtimeId(),
            "ana@test.com",
            fixture.seatIds()
        );

        List<HttpCallResult> results = runConcurrently(5, i -> postReservation(sharedKey, payload));

        long created = results.stream().filter(r -> r.status() == 201).count();
        long replayed = results.stream()
            .filter(r -> r.status() == 200 && "true".equals(r.replayHeader()))
            .count();
        Set<Long> reservationIds = results.stream()
            .map(HttpCallResult::reservationId)
            .collect(Collectors.toSet());

        assertThat(created).isEqualTo(1);
        assertThat(replayed).isEqualTo(4);
        assertThat(reservationIds).hasSize(1);

        Integer storedCount = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM reservations WHERE idempotency_key = ?",
            Integer.class,
            sharedKey
        );
        assertThat(storedCount).isEqualTo(1);

        HttpCallResult mismatch = postReservation(
            sharedKey,
            new CreateReservationRequest(fixture.showtimeId(), "otro@test.com", fixture.seatIds())
        );
        assertThat(mismatch.status()).isEqualTo(409);
    }

    @Test
    void expiredHold_allowsNewReservationAndMarksPreviousExpired() {
        TestShowtime fixture = createOnSaleShowtime(1);
        Long seatId = fixture.seatIds().getFirst();

        HttpCallResult first = postReservation(
            "expire-1-" + UUID.randomUUID(),
            new CreateReservationRequest(fixture.showtimeId(), "primero@test.com", List.of(seatId))
        );
        assertThat(first.status()).isEqualTo(201);

        jdbcTemplate.update(
            "UPDATE showtime_seats SET hold_expires_at = NOW() - INTERVAL '1 minute' WHERE id = ?",
            seatId
        );
        jdbcTemplate.update(
            "UPDATE reservations SET expires_at = NOW() - INTERVAL '1 minute' WHERE id = ?",
            first.reservationId()
        );

        HttpCallResult second = postReservation(
            "expire-2-" + UUID.randomUUID(),
            new CreateReservationRequest(fixture.showtimeId(), "segundo@test.com", List.of(seatId))
        );
        assertThat(second.status()).isEqualTo(201);
        assertThat(second.reservationId()).isNotEqualTo(first.reservationId());

        String firstStatus = jdbcTemplate.queryForObject(
            "SELECT status FROM reservations WHERE id = ?",
            String.class,
            first.reservationId()
        );
        Boolean firstItemActive = jdbcTemplate.queryForObject(
            "SELECT active FROM reservation_items WHERE reservation_id = ? AND showtime_seat_id = ?",
            Boolean.class,
            first.reservationId(),
            seatId
        );
        Boolean secondItemActive = jdbcTemplate.queryForObject(
            "SELECT active FROM reservation_items WHERE reservation_id = ? AND showtime_seat_id = ?",
            Boolean.class,
            second.reservationId(),
            seatId
        );

        assertThat(firstStatus).isEqualTo(ReservationStatus.EXPIRED.name());
        assertThat(firstItemActive).isFalse();
        assertThat(secondItemActive).isTrue();
    }

    @Test
    void partialUniqueIndex_blocksDuplicateActiveReservationItemAtDatabaseLevel() {
        TestShowtime fixture = createOnSaleShowtime(1);
        Long seatId = fixture.seatIds().getFirst();

        HttpCallResult created = postReservation(
            "idx-test-" + UUID.randomUUID(),
            new CreateReservationRequest(fixture.showtimeId(), "dbguard@test.com", List.of(seatId))
        );
        assertThat(created.status()).isEqualTo(201);

        Long secondReservationId = jdbcTemplate.queryForObject(
            """
            INSERT INTO reservations (showtime_id, customer_email, status, total_cents, currency, expires_at, idempotency_key)
            VALUES (?, 'bypass@test.com', 'PENDING', 50000, 'MXN', NOW() + INTERVAL '10 minutes', ?)
            RETURNING id
            """,
            Long.class,
            fixture.showtimeId(),
            "bypass-" + UUID.randomUUID()
        );

        assertThatThrownBy(() -> jdbcTemplate.update(
            """
            INSERT INTO reservation_items (reservation_id, showtime_seat_id, price_cents, active)
            VALUES (?, ?, 50000, TRUE)
            """,
            secondReservationId,
            seatId
        )).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void confirmAndCancelTransitions_enforceStateRulesAndReleaseSeats() {
        TestShowtime fixture = createOnSaleShowtime(2);
        Long seatA = fixture.seatIds().get(0);
        Long seatB = fixture.seatIds().get(1);

        HttpCallResult resA = postReservation(
            "confirm-" + UUID.randomUUID(),
            new CreateReservationRequest(fixture.showtimeId(), "confirm@test.com", List.of(seatA))
        );
        assertThat(resA.status()).isEqualTo(201);

        HttpCallResult confirmed = postAction("/api/v1/reservations/" + resA.reservationId() + "/confirm");
        assertThat(confirmed.status()).isEqualTo(200);
        assertThat(confirmed.reservationStatus()).isEqualTo(ReservationStatus.CONFIRMED);

        HttpCallResult confirmedAgain = postAction("/api/v1/reservations/" + resA.reservationId() + "/confirm");
        assertThat(confirmedAgain.status()).isEqualTo(200);

        HttpCallResult cancelAfterConfirm = postAction("/api/v1/reservations/" + resA.reservationId() + "/cancel");
        assertThat(cancelAfterConfirm.status()).isEqualTo(409);

        String seatAStatus = jdbcTemplate.queryForObject(
            "SELECT status FROM showtime_seats WHERE id = ?",
            String.class,
            seatA
        );
        assertThat(seatAStatus).isEqualTo(SeatStatus.SOLD.name());

        HttpCallResult resB = postReservation(
            "cancel-" + UUID.randomUUID(),
            new CreateReservationRequest(fixture.showtimeId(), "cancel@test.com", List.of(seatB))
        );
        HttpCallResult cancelled = postAction("/api/v1/reservations/" + resB.reservationId() + "/cancel");
        assertThat(cancelled.status()).isEqualTo(200);
        assertThat(cancelled.reservationStatus()).isEqualTo(ReservationStatus.CANCELLED);

        HttpCallResult rebooked = postReservation(
            "rebook-" + UUID.randomUUID(),
            new CreateReservationRequest(fixture.showtimeId(), "newbuyer@test.com", List.of(seatB))
        );
        assertThat(rebooked.status()).isEqualTo(201);
    }

    @Test
    void missingIdempotencyKey_returns400() {
        TestShowtime fixture = createOnSaleShowtime(1);
        CreateReservationRequest payload = new CreateReservationRequest(
            fixture.showtimeId(),
            "nokey@test.com",
            fixture.seatIds()
        );

        int status = restClient.post()
            .uri("/api/v1/reservations")
            .contentType(MediaType.APPLICATION_JSON)
            .body(payload)
            .exchange((req, res) -> res.getStatusCode().value());

        assertThat(status).isEqualTo(400);
    }

    private TestShowtime createOnSaleShowtime(int seatCount) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Long venueId = venueService.createVenue(
            new CreateVenueRequest("Recinto Test " + suffix, "Veracruz", "Calle " + suffix)
        ).id();

        venueService.generateSeats(venueId, new GenerateSeatsRequest("GENERAL", List.of("A"), seatCount));

        Long eventId = eventService.createEvent(
            new CreateEventRequest("Evento Test " + suffix, "Prueba concurrencia", "Musica")
        ).id();
        eventService.updateStatus(eventId, EventStatus.PUBLISHED);

        Instant start = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        Long showtimeId = showtimeService.createShowtime(
            eventId,
            new CreateShowtimeRequest(venueId, start, start.plus(2, ChronoUnit.HOURS), 50000L, "MXN", Map.of())
        ).id();
        showtimeService.updateStatus(showtimeId, ShowtimeStatus.ON_SALE);

        List<Long> seatIds = showtimeService.listShowtimeSeats(showtimeId, SeatStatus.AVAILABLE).stream()
            .map(ShowtimeSeatResponse::showtimeSeatId)
            .toList();

        return new TestShowtime(showtimeId, seatIds);
    }

    private HttpCallResult postReservation(String idempotencyKey, CreateReservationRequest payload) {
        return restClient.post()
            .uri("/api/v1/reservations")
            .contentType(MediaType.APPLICATION_JSON)
            .header("Idempotency-Key", idempotencyKey)
            .body(payload)
            .exchange((req, res) -> {
                int status = res.getStatusCode().value();
                String replay = res.getHeaders().getFirst("X-Idempotent-Replay");
                if (res.getStatusCode().is2xxSuccessful()) {
                    ReservationResponse body = res.bodyTo(ReservationResponse.class);
                    return new HttpCallResult(status, replay, body.id(), body.status());
                }
                return new HttpCallResult(status, replay, null, null);
            });
    }

    private HttpCallResult postAction(String uri) {
        return restClient.post()
            .uri(uri)
            .exchange((req, res) -> {
                int status = res.getStatusCode().value();
                if (res.getStatusCode().is2xxSuccessful()) {
                    ReservationResponse body = res.bodyTo(ReservationResponse.class);
                    return new HttpCallResult(status, null, body.id(), body.status());
                }
                return new HttpCallResult(status, null, null, null);
            });
    }

    private List<HttpCallResult> runConcurrently(int threads, IntTask task) throws Exception {
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<HttpCallResult>> futures = new ArrayList<>(threads);

        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                final int index = i;
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timeout esperando sincronizacion de hilos");
                    }
                    return task.run(index);
                }));
            }

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<HttpCallResult> results = new ArrayList<>(threads);
            for (Future<HttpCallResult> future : futures) {
                results.add(future.get(15, TimeUnit.SECONDS));
            }
            return results;
        }
    }

    @FunctionalInterface
    private interface IntTask {
        HttpCallResult run(int index) throws Exception;
    }

    private record TestShowtime(Long showtimeId, List<Long> seatIds) {
    }

    private record HttpCallResult(
        int status,
        String replayHeader,
        Long reservationId,
        ReservationStatus reservationStatus
    ) {
    }
}
