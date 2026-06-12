# Challenge de Implementación — System Design

> Fuente: `iol-challenge-actualizado.pdf` — convertido 2026-06-11

## Bienvenida

Sección de código práctico del proceso de entrevista de system design.

## Objetivo

Seguir los conceptos de **"System Design Interview – An Insider's Guide" (Vol 1)** de Alex Xu.
El libro cubre arquitectura de alto nivel; este challenge se enfoca en la **implementación**.

Elegir un problema del libro → crear un repositorio nuevo → implementar un prototipo funcional.

## Reglas

- **OBLIGATORIO** entregar una solución funcional, correcta, bien diseñada y con tests.
- **PERMITIDO** usar: Java, C#, Kotlin, Go, TypeScript, Python. (Otro lenguaje → consultar primero.)
- **RECOMENDADO** usar cualquier herramienta de IA (Copilot, Claude Code, etc.).
- Si no entendés un fragmento de código generado por IA → **documentarlo con un comentario claro**.
- **Cualquier función, clase o módulo sin documentar = se asume que lo entendés completamente.**
  - Tenés que poder responder preguntas sobre él.
  - No poder hacerlo **bajará tu puntaje**.
- El código no comprendido debe ser **mínimo, idealmente nulo**.

## Prioridades (obligatorio → deseable)

### Obligatorio
- [ ] Código correcto que **compila y pasa los tests** — código que no compila o falla los tests no será revisado.
- [ ] Tests exhaustivos para la **lógica central**.
- [ ] Diseño elegante (recomendado: [APOSD de Ousterhout](https://www.amazon.com/Philosophy-Software-Design-2nd/dp/173210221X/)).
- [ ] Manejo correcto de errores.
- [ ] Uso de concurrencia si corresponde (sin optimizar prematuramente).
- [ ] Evitar sobreingeniería.
- [ ] **Evitar "AI slop"** (código generado sin criterio que infla sin aportar valor).

### Deseable
- Logging, métricas, facilidad de deployment.
- Diseño defensivo (timeouts, connection pools dimensionados, circuit breakers).
- Buenos comentarios / documentación (mejor escribir algunos propios que dejar que la IA inunde todo).

## Cómo entregar

1. Crear un repositorio nuevo para la solución.
2. Crear una carpeta con el nombre del problema elegido (ej: `/rate-limiter`).
3. Incluir un `DESIGN.md` dentro explicando decisiones arquitectónicas, trade-offs y cómo se usó la IA.
4. Enviar el link al repositorio.
5. Sin límite de tiempo (salvo indicación de un miembro del equipo).

---

## Problema elegido: Rate Limiter (Capítulo 4)

---

## Checklist de entrega

### Código y tests
- [ ] `mvn clean verify` pasa sin errores (compila + todos los tests en verde)
- [ ] `SlidingWindowRateLimiterTest` — 10 unit tests del algoritmo pasando
- [ ] `RateLimiterConcurrencyTest` — test de 20 threads pasando
- [ ] `NotificationControllerIntegrationTest` — 7 integration tests pasando
- [ ] Request número `limit+1` recibe HTTP 429 (smoke test manual)
- [ ] Headers `X-RateLimit-Limit`, `X-RateLimit-Remaining`, `X-RateLimit-Reset`, `Retry-After` presentes en 429

### Diseño y código
- [ ] Ninguna clase del `domain/` importa Spring/JPA/Lombok
- [ ] `SlidingWindowRateLimiter` — podés explicar cada línea del algoritmo sin mirar el código
- [ ] `InMemoryRateLimitStore` — podés explicar el ConcurrentHashMap anidado y por qué AtomicLong
- [ ] `JwtTenantFilter` — podés explicar por qué no verificamos la firma del JWT
- [ ] `RateLimiterFilter` — podés explicar el fail-open y por qué
- [ ] Regla de especificidad (`specificity()`) — podés explicar el scoring 4+2+1

### Documentación
- [ ] `rate-limiter/DESIGN.md` completo (algoritmo, trade-offs, cómo se usó IA)
- [ ] 5 ADRs en `rate-limiter/adr/` (adr-001 a adr-005) — podés defender cada decisión
- [ ] Fragmentos no entendidos del 100% documentados con comentario `// NOTE: revisar`

### Repositorio
- [ ] Repositorio creado y accesible
- [ ] Limpieza: borrar archivos viejos (`tools/*.md` flat, directorio `skills/`)
- [ ] Link enviado al equipo

¡Buena suerte!

> Versión: 89f729a
