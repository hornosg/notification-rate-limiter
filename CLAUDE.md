# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Context

System design interview challenge: implementing a **Rate Limiter** (Alex Xu, System Design Interview Vol 1, Cap 4) as a Spring Boot service. See `CHALLENGE.md` for evaluation criteria and `rate-limiter/DESIGN.md` for architectural decisions.

**Critical constraint**: the rate limiter core algorithm must be implemented from scratch — no Resilience4j `RateLimiter`, Bucket4j, or Guava `RateLimiter`. Every line must be defensible in an interview.

## Build & Test

The project root IS the Spring Boot root (pom.xml at `/Users/hornosg/MyProjects/notification-rate-limiter/`).

```bash
./mvnw clean verify                                          # build + all tests
./mvnw test -Dtest=SlidingWindowRateLimiterTest              # single unit test class
./mvnw test -Dtest=RateLimiterConcurrencyTest                # concurrency test
./mvnw test -Dtest=NotificationControllerIntegrationTest     # integration tests
./mvnw spring-boot:run                                       # run service locally (port 8080)
```

Manual smoke test:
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

## Architecture

**Hexagonal + DDD**. Dependency rule: `infrastructure → domain`, never the reverse.

```
domain/
  model/    — Value objects (RateLimitKey, RateLimitRule, RateLimitResult). Immutable, no Spring.
  port/     — Interfaces only: RateLimitStore (out-port), RateLimiterUseCase (in-port).
  service/  — SlidingWindowRateLimiter: pure algorithm, no framework imports.

infrastructure/
  config/   — @Configuration beans; reads rate-limiter rules from application.yml.
  store/    — InMemoryRateLimitStore: ConcurrentHashMap<String, ConcurrentHashMap<Long, AtomicLong>>.
  web/      — RateLimiterFilter (OncePerRequestFilter) + NotificationController.
```

## Algorithm: Sliding Window Counter

Formula in `SlidingWindowRateLimiter`:
```
estimated = count_prev_window × (1 - elapsed_fraction) + count_current_window
```
Where `elapsed_fraction = (now - current_window_start) / window_duration`.

Two counters per key: previous window count + current window count. O(1) memory.

## Rate Limit Key

Extracted from JWT Bearer token claims (`tenantId`, `projectId`) + request path:
```
key = "{tenantId}:{projectId}:{request.path}"
```

JWT payload is Base64URL-decoded (no signature verification — auth filter runs first).
Rules resolved from `application.yml` — most specific match wins (tenant+project+path > wildcard).
No JWT present → key = `"anonymous:*:{path}"` → most restrictive default rule applies.

## HTTP 429 Contract

On limit exceeded, the filter writes directly to the response (does not propagate to controller):
```
HTTP 429 Too Many Requests
X-RateLimit-Limit, X-RateLimit-Remaining, X-RateLimit-Reset, Retry-After
```

## Concurrency Model

`AtomicLong.incrementAndGet()` — CAS-based, lock-free. Accepted trade-off: under extreme contention a burst of ~1 extra request may pass at window boundaries (same trade-off Cloudflare accepts). If exact precision is required → switch to `synchronized` block in `InMemoryRateLimitStore`.

## Key Reference Files

- `CHALLENGE.md` — evaluation criteria (read before every PR)
- `RATE-LIMITER-101.md` — algorithm reference + edge cases
- `rate-limiter/DESIGN.md` — architectural decisions, trade-offs table
- `rate-limiter/adr/` — 5 ADRs documenting every non-obvious decision
- `tools/system-design-rate-limiter-skill/SKILL.md` — quick reference from Alex Xu Cap 4
- `tools/aposd-design-skill/SKILL.md` — Ousterhout principles + red flags checklist
- `tools/hexagonal-ddd-skill/SKILL.md` — layer rules and wiring patterns
- `tools/hexagonal-ddd-java-spring-boot/SKILL.md` — Spring Boot wiring patterns
- `tools/adr-template-skill/SKILL.md` — ADR template
