# ADR-001: No usar librerías de rate limiting de terceros para el core algorítmico

**Fecha**: 2026-06-11  
**Estado**: Aceptado

---

## Contexto

Existen librerías maduras que implementan algoritmos de rate limiting listos para usar en JVM. La pregunta es: ¿las usamos o implementamos el algoritmo desde cero?

El challenge tiene una restricción explícita: cualquier código no entendido debe estar documentado, y el entrevistador va a preguntar sobre cada línea. Además, el challenge penaliza "AI slop" y overengineering — y el código de una librería es, por definición, código que no escribimos.

---

## Decisión

**No usar librerías de rate limiting de terceros para el algoritmo core.**  
El algoritmo de sliding window counter se implementa desde cero en `SlidingWindowRateLimiter.java`.

---

## Alternativas evaluadas

### Resilience4j `RateLimiter`

Resilience4j es una librería de resiliencia para JVM (circuit breaker, retry, rate limiter, bulkhead). Su `RateLimiter` implementa **token bucket** con ventana fija atómica.

```java
// Cómo se usaría:
RateLimiterConfig config = RateLimiterConfig.custom()
    .limitForPeriod(10)
    .limitRefreshPeriod(Duration.ofSeconds(1))
    .timeoutDuration(Duration.ofMillis(0))
    .build();
RateLimiter limiter = RateLimiter.of("notification-api", config);

// En el filtro:
if (!limiter.acquirePermission()) {
    response.setStatus(429);
}
```

**Por qué no elegida:**
- El algoritmo interno usa `AtomicReference` + CAS sobre un estado inmutable — correcto y eficiente, pero no podría explicarlo en detalle sin leer su código fuente.
- El modelo mental es "permisos por periodo" → no hay concepto de ventana deslizante; es fixed window.
- Está diseñado para resiliencia local (un servicio protegiéndose a sí mismo), no multi-tenant configurable por YAML.
- **Para otro proyecto donde ya se usa Resilience4j**: ideal para circuit breaking + rate limiting en un mismo stack, sin querer implementar el algoritmo.

### Bucket4j

La librería más completa de rate limiting para Java. Implementa **token bucket** con soporte a Redis, Hazelcast, Infinispan.

```java
// Cómo se usaría:
Bandwidth limit = Bandwidth.classic(10, Refill.greedy(10, Duration.ofMinutes(1)));
Bucket bucket = Bucket.builder().addLimit(limit).build();

if (!bucket.tryConsume(1)) {
    response.setStatus(429);
}
```

**Por qué no elegida:**
- Excelente para producción: thread-safe, distribuido, preciso.
- Tiene filtros listos para Spring MVC y Spring WebFlux.
- Pero: usar Bucket4j en este challenge significaría **que el core del algoritmo no es nuestro**. El entrevistador va a preguntar "¿cómo funciona `tryConsume()`?" y no podríamos responder sin haberlo leído.
- **Para otro proyecto** donde necesiten rate limiting multi-node con Redis y no necesiten demostrar el algoritmo: Bucket4j es la primera opción.

### Guava `RateLimiter`

`RateLimiter` de Google Guava implementa **token bucket** con warm-up (modo SmoothBursty y SmoothWarmingUp).

```java
// Cómo se usaría:
RateLimiter limiter = RateLimiter.create(10.0); // 10 req/s

if (!limiter.tryAcquire()) {
    response.setStatus(429);
}
```

**Por qué no elegida:**
- Diseñado para rate limiting de una sola dimensión (req/s global), no multi-tenant.
- No soporta ventana configurable.
- Blocking por defecto (`acquire()` bloquea hasta que hay un token): peligroso en un servidor web.
- **Para otro proyecto** donde necesiten controlar throughput de llamadas salientes (ej. llamar a una API externa a máximo N req/s): Guava RateLimiter es la herramienta correcta y simple.

### Spring Cloud Gateway + filtros built-in

Spring Cloud Gateway tiene un `RequestRateLimiter` filter que usa Redis para rate limiting.

**Por qué no elegida:**
- Agrega Spring Cloud Gateway como dependencia de infraestructura.
- El algoritmo está dentro de la librería (Redis Lua script), no en nuestro código.
- Overkill para un solo servicio demo.
- **Para otro proyecto** con microservicios y API Gateway ya en la arquitectura: la opción más natural.

---

## Consecuencias

**Positivas:**
- Cada línea del algoritmo es nuestra. Podemos explicar la matemática del sliding window en la entrevista.
- El código es exactamente tan complejo como el problema requiere — no más.
- Tests del algoritmo son tests de nuestro código, no de una librería.

**Negativas / trade-offs aceptados:**
- Más código propio a mantener vs. usar una librería battle-tested.
- Posibles edge cases que las librerías ya resolvieron y nosotros podemos cometer.
- Mitigación: tests comprehensivos, especialmente de concurrencia y bordes de ventana.

---

## Resumen para la entrevista

> "Decidí no usar Resilience4j, Bucket4j ni Guava RateLimiter porque el objetivo del challenge es implementar y entender el algoritmo, no envolverlo. Para un proyecto de producción real sin estas restricciones, elegiría Bucket4j con Redis por su soporte multi-node y su madurez."
