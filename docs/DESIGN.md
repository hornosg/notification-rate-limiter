# Rate Limiter — Design Document

> Challenge: System Design Interview Vol 1, Cap 4 (Alex Xu)  
> Implementación: notification-service en Spring Boot (Hexagonal + DDD)

---

## 1. Planteo del Problema

Diseñar e implementar un rate limiter dentro de un servicio de notificaciones.  
El rate limiter debe:
- Controlar la tasa de requests por **tenant** y por **proyecto** (multi-tenant, multi-proyecto).
- Aplicarse **en el borde** del servicio (antes de que el request llegue a la lógica de negocio).
- Retornar `HTTP 429` con headers informativos cuando se supera el límite.
- Ser **defendible línea a línea** — sin librerías de rate limiting de terceros.

---

## 2. Requisitos

### Funcionales
- [ ] Limitar requests por clave compuesta: `tenant + proyecto + ruta`.
- [ ] Configurar límites distintos por tenant/proyecto (multi-tenant).
- [ ] Retornar `HTTP 429 Too Many Requests` al exceder el límite.
- [ ] Incluir headers: `X-RateLimit-Limit`, `X-RateLimit-Remaining`, `X-RateLimit-Reset`, `Retry-After`.
- [ ] Funcionar correctamente bajo concurrencia (múltiples threads simultáneos).

### No Funcionales
- **Latencia añadida**: < 1ms en el happy path (operación en memoria).
- **Precisión**: suficiente para demostrar el concepto; sliding window counter acepta ~0.003% error.
- **Throughput objetivo**: demostrar correctness a 10-50 RPS; la arquitectura soporta más.
- **Sin SPOF**: en-memoria → no depende de infra externa.
- **Testeable**: el algoritmo core debe ser testeable sin Spring context (unit tests puros).
- **Swappable**: el store de contadores detrás de una interfaz; swap a Redis sin cambiar algoritmo.

### Fuera de scope (explícito)
- Redis / store distribuido (fuera de scope para esta demo; la interfaz lo permite).
- Autenticación/autorización.
- Persistencia de notificaciones.
- UI.

---

## 3. Algoritmo: Sliding Window Counter

### Opciones evaluadas

| Algoritmo | Precisión | Memoria | Burst | Complejidad impl. | Elección |
|---|---|---|---|---|---|
| Fixed Window Counter | Media | O(1) | Sí | Baja | No — edge case de borde |
| Token Bucket | Alta | O(1) | Sí | Media | Alternativa válida |
| Sliding Window Log | Exacta | O(req) | - | Media | No — memoria crece con carga |
| **Sliding Window Counter** | **Alta** | **O(1)** | **Parcial** | **Media** | **✅ Elegida** |

### Por qué Sliding Window Counter

1. **O(1) memoria**: solo 2 contadores por key (ventana actual + anterior). Escala sin problema.
2. **Sin edge case de Fixed Window**: la interpolación suaviza el borde.
3. **Defendible matemáticamente**: la fórmula es simple y se puede explicar en 30 segundos.
4. **Usado en producción**: Cloudflare lo usa para sus rate limiters HTTP.

### Fórmula

```
count_estimado = count_ventana_anterior × (1 - fraccion_ventana_actual_transcurrida)
              + count_ventana_actual
```

**Ejemplo**: límite = 10 req/min, ventana = 60s.
- ventana anterior: 8 requests.
- 45s transcurridos en ventana actual → fracción = 45/60 = 0.75.
- ventana actual: 3 requests.
- `count = 8 × (1 - 0.75) + 3 = 2 + 3 = 5` → debajo del límite, permitir.

### Invariante que testear
- Exactamente `limit` requests deben pasar en cualquier ventana deslizante de 1 minuto.
- El request número `limit+1` debe recibir 429.
- Los contadores se resetean correctamente al avanzar la ventana.

---

## 4. Dónde vive el Rate Limiter

### Opción A: `javax.servlet.Filter` (OncePerRequestFilter)
- Se ejecuta antes de llegar a cualquier Controller.
- Acceso directo a `HttpServletRequest` / `HttpServletResponse`.
- Sin Spring magic — el código es plain Java más fácil de defender.
- **Elegida** ✅.

### Opción B: Spring `HandlerInterceptor`
- Se ejecuta después del DispatcherServlet (post-routing).
- Más Spring-coupling.

### Opción C: Spring Security filter chain
- Overkill para este challenge.

**Ubicación en Hexagonal**: el filtro vive en **infrastructure/web** (adaptador de entrada). 
Invoca al `RateLimiterPort` (interfaz del dominio). El algoritmo vive en **domain/service**.

---

## 5. Modelo Multi-Tenant / Multi-Proyecto

### Clave de rate limiting

```
key = "{tenantId}:{projectId}:{path}"
```

Ejemplos:
- `"acme:project-a:/api/notifications"` → 100 req/min
- `"acme:project-b:/api/notifications"` → 50 req/min
- `"globex:project-x:/api/notifications"` → 200 req/min

### Configuración

Configuración via `application.yml`:

```yaml
rate-limiter:
  rules:
    - tenant: acme
      project: project-a
      path: /api/notifications
      limit: 100
      window-seconds: 60
    - tenant: acme
      project: project-b
      path: /api/notifications
      limit: 50
      window-seconds: 60
    - tenant: "*"        # default rule
      project: "*"
      path: "/**"
      limit: 10
      window-seconds: 60
```

Resolución: match más específico gana (tenant+project+path > tenant+* > *).

### Extracción de tenant/proyecto del request

La identidad viene del **JWT Bearer token** en el header `Authorization`. El filtro `JwtTenantFilter` decodifica el payload (Base64URL, sin verificar firma — la verificación ocurre en el API Gateway upstream) y extrae los claims `tenantId` y `projectId`.

```
Authorization: Bearer eyJhbGciOiJub25lIn0.eyJ0ZW5hbnRJZCI6ImFjbWUiLCJwcm9qZWN0SWQiOiJwcm9qZWN0LWEifQ.
```

Claims extraídos → request attributes (`rateLimiter.tenantId`, `rateLimiter.projectId`) → leídos por `RateLimiterFilter`.

Si no hay JWT o el token es malformado → `RateLimitKey.anonymous(path)` → regla wildcard (`limit=3`).

Ver **ADR-002** para la decisión completa.

---

## 6. Manejo de Errores — HTTP 429

### Response body (JSON)

```json
{
  "status": 429,
  "error": "Too Many Requests",
  "message": "Rate limit exceeded. Retry after 30 seconds.",
  "retryAfterSeconds": 30
}
```

### Headers

```
X-RateLimit-Limit: 100
X-RateLimit-Remaining: 0
X-RateLimit-Reset: 1686000060
Retry-After: 30
```

`X-RateLimit-Reset` = epoch Unix del inicio de la próxima ventana.

---

## 7. Almacenamiento de Contadores — Interfaz Swappable

### Interfaz (puerto de dominio)

```java
public interface RateLimitStore {
    /**
     * Retorna el conteo actual para la key en la ventana [windowStart, windowStart+windowSeconds).
     * Incrementa el contador atómicamente.
     */
    long incrementAndGet(String key, long windowStart);

    long get(String key, long windowStart);
}
```

### Implementación In-Memory

```
ConcurrentHashMap<String, ConcurrentHashMap<Long, AtomicLong>>
              ^key                    ^windowStart  ^count
```

- `ConcurrentHashMap` → thread-safe para reads/writes concurrentes.
- `AtomicLong.incrementAndGet()` → CAS atómico, sin locks.
- Cleanup automático de ventanas viejas (scheduled task o lazy cleanup).

### Implementación Redis (futura, mismo puerto)

```java
// Lua script para atomicidad:
// INCR key:windowStart
// EXPIRE key:windowStart windowSeconds+1
```

> La interfaz es el contrato. La implementación es intercambiable sin tocar el algoritmo.

---

## 8. Concurrencia

### Problema
Dos threads simultáneos leen `count=9` (límite=10), ambos incrementan → `count=11`, se permitieron 2 requests extra.

### Solución

`AtomicLong.incrementAndGet()` garantiza que el increment es atómico via CAS (Compare-And-Swap) en la JVM. No bloquea (lock-free). Rendimiento alto bajo contención moderada.

Para sliding window: el read de la ventana anterior + increment de la actual son dos operaciones. El peor caso: un request extra se cuela en el borde. Esto es **acceptable trade-off** documentado — exactamente el mismo trade-off que Cloudflare acepta.

> ⚠️ **Decisión a discutir**: si se requiere precisión exacta bajo alta concurrencia → usar `synchronized` o `ReentrantLock`. Elegir AtomicLong es un trade-off consciente de performance vs. exactitud.

---

## 9. Estructura de Directorios (propuesta)

```
notification/
├── CHALLENGE.md
├── RATE-LIMITER-101.md
├── tools/
│   ├── hexagonal-ddd.md          # guía/skill: arquitectura Hexagonal + DDD en Spring
│   ├── aposd-review.md           # guía/skill: checklist elegancia APOSD
│   └── adr-template.md           # template ADR (Architecture Decision Record)
└── rate-limiter/
    ├── DESIGN.md                  # este archivo
    ├── pom.xml
    └── src/
        ├── main/java/com/iol/notification/
        │   ├── domain/
        │   │   ├── model/
        │   │   │   ├── RateLimitKey.java       # value object: tenant+project+path
        │   │   │   ├── RateLimitRule.java      # límite + ventana configurados
        │   │   │   └── RateLimitResult.java    # permitido/bloqueado + headers
        │   │   ├── port/
        │   │   │   ├── RateLimitStore.java     # interfaz del store (out-port)
        │   │   │   └── RateLimiterUseCase.java # interfaz del caso de uso (in-port)
        │   │   └── service/
        │   │       └── SlidingWindowRateLimiter.java  # algoritmo core ← ENTENDEMOS CADA LÍNEA
        │   └── infrastructure/
        │       ├── config/
        │       │   └── RateLimiterConfig.java  # leer rules de application.yml
        │       ├── store/
        │       │   └── InMemoryRateLimitStore.java  # ConcurrentHashMap + AtomicLong
        │       └── web/
        │           ├── RateLimiterFilter.java  # OncePerRequestFilter — borde del servicio
        │           └── NotificationController.java  # endpoint mínimo para demostrar el flujo
        └── test/java/com/iol/notification/
            ├── domain/
            │   └── SlidingWindowRateLimiterTest.java  # unit tests del algoritmo puro
            └── infrastructure/
                ├── RateLimiterFilterTest.java          # integration test del filtro
                └── RateLimiterConcurrencyTest.java     # test de concurrencia con latch
```

---

## 10. Cómo usé IA

- **Claude Code** asistió en: estructura del proyecto, redacción de DESIGN.md, RATE-LIMITER-101.md.
- **Algoritmo core** (`SlidingWindowRateLimiter.java`): escrito con guía de IA pero entendido y revisado línea a línea. Puedo explicar cada expresión matemática.
- **Tests de concurrencia**: diseñados con asistencia de IA; entiendo el uso de `CountDownLatch`, `ExecutorService`, y por qué esos patrones prueban correctness bajo contención.
- **Código que NO entiendo**: ninguno — o está comentado con `// NOTE: no entiendo esto` si algún fragmento quedó sin clarificar.

---

## 11. Decisiones Ambiguas (a discutir antes de codear)

| # | Decisión | Opciones | Pendiente |
|---|---|---|---|
| 1 | **Identificación de tenant/proyecto** | Headers HTTP vs JWT claim | ✅ Resuelto: JWT claims (ADR-002) |
| 2 | **Precisión bajo concurrencia** | AtomicLong (fast, ~1 extra posible) vs synchronized (exacto) | Trade-off aceptado: AtomicLong |
| 3 | **Fail-open vs fail-closed** | Si el store falla: ¿permitir o bloquear? | Fail-open más common en prod |
| 4 | **Cleanup de contadores viejos** | Scheduled task vs lazy eviction | Scheduled cada 1 minuto |
| 5 | **Scope del "proyecto"** | ¿Un solo endpoint `/api/notifications`? | Sí, mínimo necesario |
