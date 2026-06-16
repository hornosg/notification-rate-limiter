# ADR Template — Architecture Decision Record

> Usar para documentar decisiones arquitectónicas no obvias.
> Crear un archivo por decisión: `adr-001-sliding-window.md`, `adr-002-in-memory-store.md`, etc.

---

## ADR-NNN: [Título de la decisión]

**Fecha**: YYYY-MM-DD  
**Estado**: Propuesto / Aceptado / Rechazado / Superado

### Contexto

¿Qué problema estamos resolviendo? ¿Qué restricciones existen?  
(2-4 oraciones. Sin relleno.)

### Decisión

¿Qué decidimos hacer?  
(1-2 oraciones directas.)

### Alternativas evaluadas

| Opción | Por qué no elegida |
|---|---|
| Opción A | ... |
| Opción B | ... |

### Consecuencias

**Positivas:**
- ...

**Negativas / trade-offs aceptados:**
- ...

### Resumen para la entrevista

> "Una oración que explica la decisión y el trade-off principal."

---

## ADRs de este proyecto

- [ADR-001: No third-party rate limiter libs](../rate-limiter/adr/adr-001-no-third-party-ratelimiter-libs.md)
- [ADR-002: JWT para identificación de tenant](../rate-limiter/adr/adr-002-jwt-tenant-identification.md)
- [ADR-003: AtomicLong para concurrencia](../rate-limiter/adr/adr-003-atomic-long-concurrency.md)
- [ADR-004: Fail-open](../rate-limiter/adr/adr-004-fail-open.md)
- [ADR-005: Sliding Window Counter](../rate-limiter/adr/adr-005-sliding-window-counter-algorithm.md)
