# Skill: System Design — Rate Limiter (Alex Xu, Cap 4)

Referencia directa del libro, sin relleno. Para usar durante la entrevista o al codear.

---

## Los 5 algoritmos — tabla de referencia rápida

| Algoritmo | Memoria | Burst | Precisión | Edge case | Quién lo usa |
|---|---|---|---|---|---|
| Token Bucket | O(1) | ✅ Sí | Alta | No | Amazon, Stripe |
| Leaky Bucket | O(queue) | ❌ No | Alta (output fijo) | No | Shopify |
| Fixed Window Counter | O(1) | Sí | Media | **Sí — borde** | — |
| Sliding Window Log | O(req) | No | **Exacta** | No | — |
| Sliding Window Counter | O(1) | Parcial | Alta (~99.997%) | No | **Cloudflare** |

---

## Token Bucket — cómo explicarlo

```
Parámetros: capacity (tamaño máximo), refill_rate (tokens/s)
Estado por key: [tokens, last_refill_timestamp]

Al llegar request:
  elapsed = now - last_refill
  tokens = min(capacity, tokens + elapsed × refill_rate)
  last_refill = now
  if tokens >= 1:
    tokens -= 1
    allow
  else:
    reject
```

**La intuición**: un balde que se llena a ritmo constante. Puedes gastar tokens acumulados (burst), pero si el balde está vacío esperas.

---

## Sliding Window Counter — la fórmula

```
estimate = count_prev_window × (1 - elapsed_fraction) + count_current_window

donde:
  elapsed_fraction = (now - currentWindowStart) / windowSize
  
si estimate + 1 > limit → 429
si no → counter_current++; allow
```

**La intuición**: "¿Cuántos requests ocurrieron en la última `windowSize` desde ahora?" No tenemos los timestamps exactos, pero sabemos cuántos hubo en cada ventana fija. Interpolamos linealmente asumiendo distribución uniforme.

**Por qué funciona**: si estás al 80% de la ventana actual, los requests del minuto anterior ocurrieron hace más de 48 segundos — solo el 20% de ellos cae dentro de tu ventana de 60s → peso = 0.20.

---

## Dónde ubicar el rate limiter (guía de Xu)

```
Client-side       → no confiable (cliente puede saltarlo)
Server-side       → control total, tu código
API Gateway       → centralizado; considerar si ya existe en la arquitectura
```

**Regla de Xu**: si ya tenés API Gateway (autenticación, IP whitelist) → agregá el rate limiter ahí. Si no → implementalo en el servidor, es más simple.

---

## Headers HTTP estándar (memorizar)

```
HTTP 429 Too Many Requests
X-RateLimit-Limit: 100          ← cuánto permite el límite configurado
X-RateLimit-Remaining: 0        ← cuánto queda en la ventana actual
X-RateLimit-Reset: 1686000060   ← epoch cuando se resetea el contador
Retry-After: 30                 ← segundos hasta poder reintentar
```

---

## Rate limiting en sistema distribuido — los dos problemas

### Problema 1: Race condition

```
Thread A lee counter = 3 (límite = 4)
Thread B lee counter = 3
Thread A escribe counter = 4 (permitido)
Thread B escribe counter = 4 (debería ser 5 — pero cree que está en límite)
```
→ Un request extra pasa.

**Solución Redis**: `INCR` es atómico. O Lua script para leer-incrementar-verificar en una operación.  
**Solución in-memory JVM**: `AtomicLong.incrementAndGet()` usa CAS (Compare-And-Swap).

### Problema 2: Sincronización entre nodos

Si cada nodo tiene su propio contador local → un cliente puede distribuir sus requests entre nodos y nunca superar el límite en ninguno.

**Solución**: Redis centralizado como fuente de verdad.  
**Anti-solución**: sticky sessions — no escala y tiene SPOF.

---

## Fault tolerance — fail-open vs fail-closed

Xu (sección "High fault tolerance"):
> "If there are any problems with the rate limiter (for example, a cache server goes offline), it does not affect the entire system."

→ **Fail-open**: si el rate limiter falla, dejar pasar los requests. El servicio sigue disponible.  
→ Fail-closed solo si el rate limiter es un control de seguridad, no de protección.

---

## Almacenamiento de contadores

| Store | Velocidad | Compartido | Persistente | Cuando usar |
|---|---|---|---|---|
| In-memory (HashMap) | Máxima | No | No | Demo, single-node |
| Redis | Alta | Sí | Configurable | Producción multi-node |
| DB relacional | Lenta | Sí | Sí | Nunca para rate limiting |

Redis commands relevantes:
- `INCR key` — incrementa atómicamente
- `EXPIRE key seconds` — TTL para cleanup automático
- Lua script — combina INCR + EXPIRE en una transacción atómica

---

## Preguntas frecuentes de entrevista y respuestas modelo

**"¿Por qué sliding window y no token bucket?"**
> Sliding window counter resuelve el edge case del borde de ventana con O(1) memoria. Token bucket es más intuitivo para bursts, pero sus dos parámetros (capacity/refill) son más difíciles de explicar a un cliente en términos de "X requests por minuto".

**"¿Qué pasa si el Redis se cae?"**
> Fail-open: dejamos pasar los requests y logueamos el error. El rate limiter es protección, no seguridad. Downtime del rate limiter != downtime del servicio.

**"¿Cómo garantizás que exactamente N requests pasen?"**
> No lo garantizo con exactitud perfecta — sliding window counter tiene ~0.003% de error en bordes de ventana bajo alta concurrencia. Es el mismo trade-off que acepta Cloudflare. Si necesito exactitud exacta, uso synchronized o Redis Lua script.

**"¿Cómo limitás por IP y por usuario al mismo tiempo?"**
> La clave de rate limiting es composable: puedo tener una regla por `ip` y otra por `userId`, cada una con su propio contador y límite. Se evalúan independientemente.
