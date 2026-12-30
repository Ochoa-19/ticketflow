package com.ochoa.ticketflow_backend.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class SeatHoldRedisStore {

    private static final Logger log = LoggerFactory.getLogger(SeatHoldRedisStore.class);
    private static final String SEAT_HOLD_PREFIX = "ticketflow:hold:seat:";
    private static final String EXPIRING_ZSET_KEY = "ticketflow:holds:expiring";

    private static final DefaultRedisScript<Long> RELEASE_SEAT_HOLD_SCRIPT = new DefaultRedisScript<>(
        "if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) else return 0 end",
        Long.class
    );

    private final StringRedisTemplate redisTemplate;

    public SeatHoldRedisStore(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void registerHoldAfterCommit(
        Long reservationId,
        Collection<Long> showtimeSeatIds,
        Instant now,
        Instant expiresAt
    ) {
        List<Long> seatIdsCopy = List.copyOf(showtimeSeatIds);
        runAfterCommit(() -> registerHold(reservationId, seatIdsCopy, now, expiresAt));
    }

    public void releaseHoldAfterCommit(Long reservationId, Collection<Long> showtimeSeatIds) {
        List<Long> seatIdsCopy = List.copyOf(showtimeSeatIds);
        runAfterCommit(() -> releaseHold(reservationId, seatIdsCopy));
    }

    public List<Long> findExpiredReservationIds(Instant now, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        try {
            Set<String> rawIds = redisTemplate.opsForZSet()
                .rangeByScore(EXPIRING_ZSET_KEY, 0.0, now.toEpochMilli(), 0, limit);
            if (rawIds == null || rawIds.isEmpty()) {
                return List.of();
            }

            List<Long> parsed = new ArrayList<>(rawIds.size());
            for (String raw : rawIds) {
                try {
                    parsed.add(Long.valueOf(raw));
                } catch (NumberFormatException ex) {
                    log.warn("Valor invalido en ZSET '{}': '{}', eliminando", EXPIRING_ZSET_KEY, raw);
                    redisTemplate.opsForZSet().remove(EXPIRING_ZSET_KEY, raw);
                }
            }
            return parsed;
        } catch (RuntimeException ex) {
            log.warn("Fallo al consultar apartados vencidos en Redis: {}", ex.getMessage());
            return List.of();
        }
    }

    public void removeFromExpiringIndex(Long reservationId) {
        try {
            redisTemplate.opsForZSet().remove(EXPIRING_ZSET_KEY, String.valueOf(reservationId));
        } catch (RuntimeException ex) {
            log.warn("Fallo al quitar reserva {} del ZSET de Redis: {}", reservationId, ex.getMessage());
        }
    }

    private void registerHold(
        Long reservationId,
        List<Long> showtimeSeatIds,
        Instant now,
        Instant expiresAt
    ) {
        Duration ttl = Duration.between(now, expiresAt);
        if (ttl.isZero() || ttl.isNegative()) {
            return;
        }
        String resValue = String.valueOf(reservationId);
        try {
            for (Long seatId : showtimeSeatIds) {
                redisTemplate.opsForValue().set(seatKey(seatId), resValue, ttl);
            }
            redisTemplate.opsForZSet().add(EXPIRING_ZSET_KEY, resValue, expiresAt.toEpochMilli());
        } catch (RuntimeException ex) {
            log.warn("Fallo al registrar hold TTL en Redis para reserva {}: {}", reservationId, ex.getMessage());
        }
    }

    private void releaseHold(Long reservationId, List<Long> showtimeSeatIds) {
        String resValue = String.valueOf(reservationId);
        try {
            for (Long seatId : showtimeSeatIds) {
                redisTemplate.execute(RELEASE_SEAT_HOLD_SCRIPT, List.of(seatKey(seatId)), resValue);
            }
            redisTemplate.opsForZSet().remove(EXPIRING_ZSET_KEY, resValue);
        } catch (RuntimeException ex) {
            log.warn("Fallo al liberar hold TTL en Redis para reserva {}: {}", reservationId, ex.getMessage());
        }
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private String seatKey(Long showtimeSeatId) {
        return SEAT_HOLD_PREFIX + showtimeSeatId;
    }
}
