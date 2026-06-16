# Skill: Hexagonal + DDD en Spring Boot

> Referencia rápida para este proyecto. No es teoría abstracta — es qué va dónde.

---

## Capas y responsabilidades

```
domain/          ← NÚCLEO. Sin dependencias externas (ni Spring, ni JPA).
  model/         ← Value Objects, Entities, Aggregates
  port/          ← Interfaces (in-ports = use cases; out-ports = stores, repos, gateways)
  service/       ← Lógica de negocio pura (implementa in-ports)

infrastructure/  ← Adaptadores. Depende del dominio; el dominio NO la conoce.
  config/        ← @Configuration, leer application.yml
  store/         ← Implementaciones de out-ports (in-memory, Redis)
  gateway/       ← Implementaciones de out-ports (APIs externas: Telegram, Twilio)
  web/           ← Controllers, Filters, DTOs de entrada/salida
  messaging/     ← (futuro) consumers/producers Kafka/RabbitMQ
```

## Regla de dependencias

```
infrastructure → domain (OK)
domain → infrastructure (NUNCA)
```

Si el dominio necesita persistir algo → define una interfaz en `domain/port/`.  
Infrastructure la implementa. Spring inyecta la implementación via `@Bean` / `@Component`.

## Value Objects vs Entities

- **Value Object**: sin identidad propia, immutable. `RateLimitKey`, `RateLimitRule`, `RateLimitResult`.
  - Implementar `equals()` + `hashCode()` por valor.
  - No tienen `@Id`.
- **Entity**: tiene identidad. En este proyecto: prácticamente ninguna en el dominio del rate limiter.

## Cómo conectar en Spring

```java
// domain/port/RateLimitStore.java
public interface RateLimitStore { ... }

// infrastructure/store/InMemoryRateLimitStore.java
@Component
public class InMemoryRateLimitStore implements RateLimitStore { ... }

// domain/service/SlidingWindowRateLimiter.java
public class SlidingWindowRateLimiter {
    private final RateLimitStore store;  // inyectado por constructor
    public SlidingWindowRateLimiter(RateLimitStore store) { this.store = store; }
}

// infrastructure/config/RateLimiterConfig.java
@Configuration
public class RateLimiterConfig {
    @Bean
    public RateLimiterUseCase rateLimiter(RateLimitStore store, List<RateLimitRule> rules) {
        return new SlidingWindowRateLimiter(store, rules, Clock.systemUTC());
    }
}
```

## Checklist antes de codear una clase

- [ ] ¿Esta clase tiene una sola responsabilidad?
- [ ] ¿El dominio NO importa nada de `infrastructure`?
- [ ] ¿Los value objects son immutables?
- [ ] ¿Las interfaces de port son la única "costura" entre capas?
- [ ] ¿Puedo testear el dominio sin Spring context? (debe ser sí)
