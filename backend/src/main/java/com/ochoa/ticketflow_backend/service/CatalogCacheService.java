package com.ochoa.ticketflow_backend.service;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Service
public class CatalogCacheService {

    private static final Logger log = LoggerFactory.getLogger(CatalogCacheService.class);

    private final StringRedisTemplate redisTemplate;
    private final JsonMapper jsonMapper;
    private final boolean enabled;

    public CatalogCacheService(
        StringRedisTemplate redisTemplate,
        JsonMapper jsonMapper,
        @Value("${ticketflow.cache.enabled:true}") boolean enabled
    ) {
        this.redisTemplate = redisTemplate;
        this.jsonMapper = jsonMapper;
        this.enabled = enabled;
    }

    public <T> Optional<T> get(String key, Class<T> type) {
        if (!enabled) {
            return Optional.empty();
        }
        String raw = null;
        try {
            raw = redisTemplate.opsForValue().get(key);
            if (raw == null) {
                return Optional.empty();
            }
            return Optional.ofNullable(jsonMapper.readValue(raw, type));
        } catch (RuntimeException ex) {
            log.warn("Fallo al leer cache Redis para key='{}': {}", key, ex.getMessage());
            if (raw != null) {
                deleteKeys(List.of(key));
            }
            return Optional.empty();
        }
    }

    public <T> Optional<T> get(String key, TypeReference<T> typeRef) {
        if (!enabled) {
            return Optional.empty();
        }
        String raw = null;
        try {
            raw = redisTemplate.opsForValue().get(key);
            if (raw == null) {
                return Optional.empty();
            }
            return Optional.ofNullable(jsonMapper.readValue(raw, typeRef));
        } catch (RuntimeException ex) {
            log.warn("Fallo al leer cache Redis para key='{}': {}", key, ex.getMessage());
            if (raw != null) {
                deleteKeys(List.of(key));
            }
            return Optional.empty();
        }
    }

    public void put(String key, Object value, Duration ttl) {
        if (!enabled || value == null || ttl == null || ttl.isZero() || ttl.isNegative()) {
            return;
        }
        try {
            String json = jsonMapper.writeValueAsString(value);
            redisTemplate.opsForValue().set(key, json, ttl);
        } catch (RuntimeException ex) {
            log.warn("Fallo al escribir cache Redis para key='{}': {}", key, ex.getMessage());
        }
    }

    public void evictAfterCommit(Collection<String> keys) {
        if (!enabled || keys == null || keys.isEmpty()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            List<String> keysCopy = List.copyOf(keys);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deleteKeys(keysCopy);
                }
            });
        } else {
            deleteKeys(keys);
        }
    }

    private void deleteKeys(Collection<String> keys) {
        try {
            redisTemplate.delete(keys);
        } catch (RuntimeException ex) {
            log.warn("Fallo al invalidar claves en Redis {}: {}", keys, ex.getMessage());
        }
    }
}
