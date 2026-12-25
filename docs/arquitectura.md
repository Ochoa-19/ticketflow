# Arquitectura y Diseño de Concurrencia — TicketFlow

## 1. Objetivo
Plataforma de reserva de eventos y venta de boletos orientada a alta concurrencia, garantizando consistencia fuerte (cero sobreventa) y tolerancia a reintentos de red.

## 2. Stack planificado por fases
- **Fase 1 (Núcleo y concurrencia):** Java 21, Spring Boot, PostgreSQL, Flyway, Testcontainers, GitHub Actions.
- **Fase 2 (Holds, caché e idempotencia):** Redis (TTL, caché, rate limiting), pagos simulados con webhooks idempotentes.
- **Fase 3 (Asincronía y tiempo real):** RabbitMQ (reintentos + DLQ), WebSockets (STOMP).
- **Fase 4 (Frontend):** Angular + TypeScript (mapa interactivo de asientos, temporizador y manejo de `409 Conflict`).
- **Fase 5 (Producción):** Spring Boot Actuator, Micrometer, logs estructurados y despliegue público.

## 3. Modelo Entidad-Relación (Fase 1)

```mermaid
erDiagram
    VENUES ||--o{ SEATS : contains
    VENUES ||--o{ SHOWTIMES : hosts
    EVENTS ||--o{ SHOWTIMES : schedules
    SHOWTIMES ||--o{ SHOWTIME_SEATS : offers
    SEATS ||--o{ SHOWTIME_SEATS : mapped_to
    SHOWTIMES ||--o{ RESERVATIONS : receives
    RESERVATIONS ||--o{ RESERVATION_ITEMS : includes
    SHOWTIME_SEATS ||--o{ RESERVATION_ITEMS : assigned_to
```

### Tablas principales
- `venues`: recintos físicos (`id`, `name`, `city`, `address`, `created_at`).
- `events`: eventos (`id`, `title`, `description`, `category`, `status`, `created_at`).
- `showtimes`: funciones por evento y recinto (`id`, `event_id`, `venue_id`, `starts_at`, `ends_at`, `status`).
- `seats`: asientos físicos (`id`, `venue_id`, `section`, `row_label`, `seat_number`).
  - Restricción: `UNIQUE (venue_id, section, row_label, seat_number)`.
- `showtime_seats`: disponibilidad y precio por función (`id`, `showtime_id`, `seat_id`, `price_cents`, `currency`, `status`, `hold_expires_at`, `version`).
  - Estados: `AVAILABLE`, `HELD`, `SOLD`, `BLOCKED`.
  - Restricción: `UNIQUE (showtime_id, seat_id)`, `CHECK (price_cents > 0)`.
- `reservations`: orden de reserva (`id`, `showtime_id`, `customer_email`, `status`, `total_cents`, `currency`, `expires_at`, `idempotency_key`, `created_at`, `updated_at`).
  - Estados: `PENDING`, `CONFIRMED`, `EXPIRED`, `CANCELLED`.
  - Restricción: `UNIQUE (idempotency_key)`.
- `reservation_items`: asientos ligados a una reserva (`id`, `reservation_id`, `showtime_seat_id`, `price_cents`, `active`).
  - Restricción crítica: índice único parcial sobre `(showtime_seat_id)` cuando `active = TRUE`.

> Los montos monetarios se almacenan como enteros en centavos (`BIGINT`) junto con código de moneda ISO 4217 (`MXN`) para evitar errores de punto flotante.

## 4. Estrategia contra doble venta y deadlocks

### Problema
Una lectura seguida de actualización (`SELECT` -> validar en Java -> `UPDATE`) sufre condiciones de carrera cuando dos hilos solicitan el mismo asiento en paralelo.

### Solución en dos capas
1. **Bloqueo pesimista ordenado en transacción:**
   - Se ordenan los `showtime_seat_id` solicitados de forma ascendente antes de bloquear filas (`SELECT ... FROM showtime_seats WHERE id IN (...) ORDER BY id FOR UPDATE`).
   - El orden determinístico evita *deadlocks* entre peticiones que comparten asientos en distinto orden.
   - Si falta algún asiento se responde `404 Not Found`.
   - Si algún asiento está `SOLD`, `BLOCKED` o `HELD` con `hold_expires_at > NOW()`, se revierte toda la transacción (atomicidad todo o nada) y se responde `409 Conflict`.
   - Si un asiento estaba `HELD` con `hold_expires_at <= NOW()`, se marca su reserva previa como `EXPIRED` y su `reservation_items.active = FALSE` antes de crear la nueva reserva.
2. **Integridad garantizada por PostgreSQL:**
   ```sql
   CREATE UNIQUE INDEX uq_active_reservation_seat
       ON reservation_items (showtime_seat_id)
       WHERE active = TRUE;
   ```

## 5. Idempotencia y códigos HTTP
- `POST /api/v1/reservations` requiere el header `Idempotency-Key`.
  - Si la clave ya existe para la misma petición, se devuelve la reserva original sin duplicar el apartado.
- Códigos esperados:
  - `201 Created`: asientos apartados correctamente (`PENDING` con TTL inicial de 10 minutos).
  - `400 Bad Request`: datos inválidos o falta `Idempotency-Key`.
  - `404 Not Found`: función o asiento inexistente.
  - `409 Conflict`: uno o más asientos ya no están disponibles.
