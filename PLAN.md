# Epic: Version Inicial — Rate Limiter + Notification Endpoint

## Objetivo

Implementar un rate limiter desde cero como demostración de un challenge de system design
(Alex Xu, Sistema Design Interview Vol 1, Cap 4).

Requisito clave: **ninguna librería de rate limiting de terceros**. Cada línea debe ser
defendible en una entrevista.

---

## Stack

- Java 21, Spring Boot 3.3
- Arquitectura Hexagonal + DDD
- Algoritmo: Sliding Window Counter (O(1) memoria, ~0.003% error — mismo que Cloudflare)
- Store: en memoria (ConcurrentHashMap + AtomicLong), interfaz swappable a Redis

---

## Orden de implementación

| # | Archivo | Descripción |
|---|---|---|
| 1 | `pom.xml` | Java 21, Spring Boot 3.3.0, web + validation. Sin libs de rate limiting |
| 2 | `domain/model/` | RateLimitKey, RateLimitRule, RateLimitResult, NotificationType, Notification (sealed), 4 subclases, NotificationRequest |
| 3 | `domain/port/` | RateLimitStore (out-port), RateLimiterUseCase (in-port), SendNotification (out-port) |
| 4 | `domain/service/` | SlidingWindowRateLimiter — algoritmo puro, Clock inyectado, sin Spring |
| 5 | `infrastructure/store/` | InMemoryRateLimitStore — @Scheduled eviction cada 60s |
| 6 | `infrastructure/gateway/` | TelegramGateway — stub vacío, implementa SendNotification |
| 7 | `infrastructure/config/` | RateLimiterProperties (@ConfigurationProperties), RateLimiterConfig (@EnableScheduling) |
| 8 | `resources/application.yml` | Reglas: acme/project-a=10, acme/project-b=5, */*=3 |
| 9 | `infrastructure/web/filter/` | JwtTenantFilter @Order(1), RateLimiterFilter @Order(2) |
| 10 | `infrastructure/web/dto/` | NotificationRequestDto (@JsonTypeInfo) + 4 subtipos + ResponseDto |
| 11 | `infrastructure/web/controller/` | NotificationController — POST /api/v1/notifications → 202 |
| 12 | `NotificationApplication.java` | @SpringBootApplication |
| 13 | `SlidingWindowRateLimiterTest` | 10 unit tests: allow/block, interpolación, fail-open, specificity |
| 14 | `RateLimiterConcurrencyTest` | 20 threads + CountDownLatch, assert allowed ∈ [limit, limit+1] |
| 15 | `NotificationControllerIntegrationTest` | @SpringBootTest + MockMvc, 7 tests |

---

## Algoritmo central

```
now                = clock.instant().getEpochSecond()
currentWindowStart = (now / windowSeconds) * windowSeconds
prevWindowStart    = currentWindowStart - windowSeconds

estimate = store.get(key, prevWindowStart) × (1 - elapsedFraction)
         + store.incrementAndGet(key, currentWindowStart)

allowed = estimate <= rule.limit()
```

Cualquier excepción del store → `RateLimitResult.failOpen()` (ADR-004).

---

## Filtros

- `JwtTenantFilter @Order(1)`: Base64URL decode del JWT payload → request attributes `rateLimiter.tenantId` / `rateLimiter.projectId`
- `RateLimiterFilter @Order(2)`: lee attributes → `RateLimitKey` → check → 429 o continúa

Sin JWT → `RateLimitKey.anonymous(path)` → regla wildcard (limit=3).

---

## Decisiones (resueltas en ADRs 001–005)

| ADR | Decisión |
|---|---|
| 001 | Sin librerías de rate limiting — implementación desde cero |
| 002 | Identidad via JWT claims, no headers HTTP |
| 003 | AtomicLong (fast, ~1 extra posible) vs synchronized (exacto) — elegido AtomicLong |
| 004 | Fail-open: store exception → permitir el request |
| 005 | Sliding Window Counter — O(1) memoria, error ~0.003% |

---

## Smoke test

```bash
TOKEN="eyJhbGciOiJub25lIiwidHlwIjoiSldUIn0.eyJ0ZW5hbnRJZCI6ImFjbWUiLCJwcm9qZWN0SWQiOiJwcm9qZWN0LWEiLCJzdWIiOiJ1c2VyLTEyMyJ9."

for i in $(seq 1 12); do
  curl -s -o /dev/null -w "Request $i: %{http_code}\n" \
    -X POST -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/json" \
    -d '{"type":"SMS","phoneNumber":"+1234567890","body":"Hello"}' \
    http://localhost:8080/api/v1/notifications
done
# Expected: 1-10 → 202, 11-12 → 429
```
