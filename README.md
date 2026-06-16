# Notification Rate Limiter

Rate limiter implementation from scratch, applied to a notification service.  
Based on **System Design Interview Vol 1, Chapter 4** (Alex Xu).

> **Constraint**: no third-party rate limiting libraries (no Resilience4j, Bucket4j, or Guava RateLimiter).  
> Every line of the core algorithm is hand-written and defensible.

## Architecture

**Hexagonal + DDD** — multi-module Maven project.

```
notification-rate-limiter/          ← parent POM (aggregator)
├── rate-limiter-core/              ← pure algorithm, zero Spring dependencies
│   └── com.iol.ratelimiter
│       ├── domain.model            RateLimitKey, RateLimitRule, RateLimitResult
│       ├── domain.port             RateLimitStore, RateLimiterUseCase, RateLimiterObserver
│       ├── domain.service          SlidingWindowRateLimiter (core algorithm)
│       └── infrastructure.store    SimpleInMemoryRateLimitStore
│
├── notification-service/           ← Spring Boot app, depends on rate-limiter-core
│   └── com.iol.notification
│       ├── application             SendNotificationUseCase (strategy dispatch)
│       ├── domain.model            Notification, NotificationRequest, NotificationType, ...
│       ├── domain.port             SendNotificationIn/Out, EmailGateway, SmsGateway, ...
│       ├── infrastructure.config   RateLimiterConfig, RateLimiterProperties
│       ├── infrastructure.gateway  TwilioSmsGateway, GmailEmailGateway, ...
│       ├── infrastructure.store    InMemoryRateLimitStore
│       ├── infrastructure.metrics  LoggingRateLimiterObserver
│       └── infrastructure.web      RateLimiterFilter, JwtTenantFilter, NotificationController
│
└── docs/
    ├── DESIGN.md                   architectural decisions and trade-offs
    └── adr/                        7 Architecture Decision Records
```

**Dependency rule**: `infrastructure → domain`, never the reverse. The domain has zero framework imports.

## Algorithm: Sliding Window Counter

```
estimated = count_prev_window × (1 - elapsed_fraction) + count_current_window
```

Two counters per key. O(1) memory. Same approach Cloudflare uses in production.

## Prerequisites

- **Java 21**
- **Maven 3.9+** (or use the included wrapper `./mvnw`)

## Build & Test

```bash
# Build + run all tests
./mvnw clean verify

# Run only unit tests (algorithm)
./mvnw test -pl rate-limiter-core -Dtest=SlidingWindowRateLimiterTest

# Run concurrency tests (20 threads)
./mvnw test -pl rate-limiter-core -Dtest=RateLimiterConcurrencyTest

# Run integration tests (Spring context + HTTP)
./mvnw test -pl notification-service -Dtest=NotificationControllerIntegrationTest

# Run use case tests
./mvnw test -pl notification-service -Dtest=SendNotificationUseCaseTest
```

## Run Locally

```bash
./mvnw spring-boot:run -pl notification-service
```

The service starts on **port 8080**.

## Smoke Test

Send 12 requests — first 10 pass, last 2 get rate-limited:

```bash
TOKEN="eyJhbGciOiJub25lIiwidHlwIjoiSldUIn0.eyJ0ZW5hbnRJZCI6ImFjbWUiLCJwcm9qZWN0SWQiOiJwcm9qZWN0LWEiLCJzdWIiOiJ1c2VyLTEyMyJ9."

for i in $(seq 1 12); do
  curl -s -o /dev/null -w "Request $i: %{http_code}\n" \
    -X POST http://localhost:8080/api/v1/notifications \
    -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/json" \
    -d '{"type":"SMS","phoneNumber":"+1234567890","body":"Hello"}'
done
```

Expected output:
```
Request 1: 202
Request 2: 202
...
Request 10: 202
Request 11: 429
Request 12: 429
```

## Rate Limiting Rules

Configured in `notification-service/src/main/resources/application.yml`:

```yaml
rate-limiter:
  rules:
    - tenant: "acme"
      project: "project-a"
      path: "/api/v1/notifications"
      limit: 10
      window-seconds: 60

    - tenant: "*"
      project: "*"
      path: "/**"
      limit: 3
      window-seconds: 60
```

Most specific rule wins (`tenant+project+path` > wildcard).

## Rate Limit Key

Extracted from JWT Bearer token claims:

```
key = "{tenantId}:{projectId}:{request.path}"
```

No JWT → falls back to `anonymous:*:{path}` with the most restrictive default rule.

## HTTP 429 Response

When rate limit is exceeded, the filter responds directly (before reaching the controller):

```
HTTP/1.1 429 Too Many Requests
X-RateLimit-Limit: 10
X-RateLimit-Remaining: 0
X-RateLimit-Reset: 1686000060
Retry-After: 30
Content-Type: application/json

{
  "status": 429,
  "error": "Too Many Requests",
  "message": "Rate limit exceeded. Retry after 30 seconds.",
  "retryAfterSeconds": 30
}
```

## Concurrency Model

- `AtomicLong.incrementAndGet()` — CAS-based, lock-free
- Accepted trade-off: under extreme contention, ~1 extra request may pass at window boundaries (same trade-off Cloudflare accepts)
- For exact precision: swap to `synchronized` in the store implementation

## Key Design Decisions (ADRs)

| ADR | Decision |
|-----|----------|
| [ADR-001](docs/adr/adr-001-no-third-party-ratelimiter-libs.md) | No third-party rate limiter libraries |
| [ADR-002](docs/adr/adr-002-jwt-tenant-identification.md) | JWT-based tenant identification |
| [ADR-003](docs/adr/adr-003-atomic-long-concurrency.md) | AtomicLong for lock-free concurrency |
| [ADR-004](docs/adr/adr-004-fail-open.md) | Fail-open on store errors |
| [ADR-005](docs/adr/adr-005-sliding-window-counter-algorithm.md) | Sliding Window Counter algorithm |
| [ADR-006](docs/adr/adr-006-strategy-pattern-gateway-selection.md) | Strategy pattern for gateway selection |
| [ADR-007](docs/adr/adr-007-filter-chain-ordering-and-latency.md) | Filter chain ordering and latency |

## Tech Stack

- Java 21
- Spring Boot 3.3
- Maven (multi-module)
- No external rate limiting dependencies

## Documentation

- [`docs/DESIGN.md`](docs/DESIGN.md) — full design document with algorithm explanation, trade-offs, and diagrams
- [`CHALLENGE.md`](CHALLENGE.md) — original challenge requirements and evaluation criteria
- [`RATE-LIMITER-101.md`](RATE-LIMITER-101.md) — rate limiting algorithms reference

## License

Private — interview challenge implementation.
