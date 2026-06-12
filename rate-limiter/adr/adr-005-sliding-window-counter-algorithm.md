# ADR-005: Sliding Window Counter como algoritmo de rate limiting

**Fecha**: 2026-06-11  
**Estado**: Aceptado

---

## Contexto

Hay que elegir el algoritmo que decide si un request pasa o se bloquea. El algoritmo es el **corazón del challenge** — es el código que más se va a interrogar.

Criterios de elección:
1. Defendible matemáticamente en una entrevista.
2. O(1) en memoria — no crece con el número de requests.
3. Sin el edge case grave del fixed window.
4. Implementable desde cero en ~50 líneas.

---

## Algoritmos evaluados

### Token Bucket

**Cómo funciona:**
- Bucket con capacidad `C`. Se agregan `R` tokens por segundo.
- Cada request consume 1 token. Si no hay tokens → rechazar.
- Estado por key: `{tokens: double, lastRefillTime: long}`.

```
Al llegar un request:
1. elapsed = now - lastRefillTime
2. tokens = min(capacity, tokens + elapsed × refillRate)
3. lastRefillTime = now
4. if tokens >= 1: tokens -= 1; permitir
5. else: rechazar
```

**Pros:**
- Permite burst hasta `C` tokens acumulados.
- O(1) memoria: 2 variables por key.
- Usado en producción por Amazon y Stripe.

**Contras:**
- Dos parámetros a tunear (capacity y refill rate) con semánticas distintas.
- El burst puede ser confuso: si nadie llama por 10 minutos, se acumulan tokens y el siguiente minuto puede enviar una ráfaga mayor al límite por segundo.
- Implementación con tiempo flotante requiere cuidado con la precisión.

**Por qué no elegida:** el sliding window counter demuestra más profundidad técnica y tiene matemática más interesante para discutir en la entrevista.

---

### Leaky Bucket

**Cómo funciona:**
- Queue FIFO de tamaño fijo. Requests se procesan a tasa constante (outflow rate).
- Si queue llena → drop el request.

**Pros:**
- Output rate constante → ideal para proteger sistemas downstream sensibles a bursts.

**Contras:**
- No permite bursts legítimos (un usuario que no usó nada en 59s no puede enviar 2 req en el segundo 60).
- Si hay carga alta, requests antiguos en queue pueden expirar antes de procesarse.
- No es un "rate limiter" en el sentido de "N requests por ventana" — es un rate shaper.

**Por qué no elegida:** no responde bien a la pregunta "cuántos requests por minuto puede hacer este tenant".

---

### Fixed Window Counter

**Cómo funciona:**
- Divide el tiempo en ventanas fijas (ej. [00:00, 01:00), [01:00, 02:00)).
- Un contador por ventana. Al llegar un request: si counter < limit → incrementar y permitir.

```
windowStart = floor(now / windowSize) × windowSize
counter[key][windowStart]++
if counter > limit: rechazar
```

**Pros:**
- Simplicidad extrema. Fácil de implementar y entender.
- O(1) memoria: 1 counter por key.

**Contras (crítico):**
- **Edge case de borde de ventana**: un cliente puede enviar `limit` requests al final de la ventana N y `limit` requests al inicio de la ventana N+1. En 2 segundos manda `2×limit` requests — el doble del límite.
- Xu lo ilustra: con límite de 5/min, se pueden enviar 10 en 2 segundos cruzando el borde.

**Por qué no elegida:** el edge case hace que el límite no sea lo que parece. Difícil de defender.

---

### Sliding Window Log

**Cómo funciona:**
- Guarda el timestamp de cada request en un log (lista ordenada).
- Al llegar un request: eliminar timestamps más viejos que `now - windowSize`, contar los restantes.
- Si count < limit → agregar timestamp y permitir.

**Pros:**
- **Exactitud perfecta**: en cualquier ventana deslizante de `windowSize` segundos, el count es preciso.
- Sin edge case de borde.

**Contras:**
- **O(requests) memoria**: guarda un timestamp por request. Con 100 req/s y ventana de 60s → 6000 timestamps por key. Con 100 keys → 600,000 entradas en memoria.
- Si el store es Redis: cada request hace un ZADD + ZRANGEBYSCORE + ZCARD → 3 operaciones vs 1 INCR.

**Por qué no elegida:** el consumo de memoria es prohibitivo a escala. No es O(1).

---

### Sliding Window Counter ← elegida

**Cómo funciona:**

Combina dos Fixed Windows + interpolación lineal para aproximar una ventana deslizante real.

Estado por key: `{count_ventana_anterior, count_ventana_actual, windowStart_actual}`.

```
Al llegar un request en momento t:
1. windowSize = duración de la ventana (ej. 60s)
2. currentWindowStart = floor(t / windowSize) × windowSize
3. prevWindowStart = currentWindowStart - windowSize

4. elapsedInCurrent = t - currentWindowStart          // ej. 45s de 60s
5. fractionOfPrev = 1 - (elapsedInCurrent / windowSize) // ej. 1 - 0.75 = 0.25

6. estimatedCount = counter[prevWindowStart] × fractionOfPrev
                  + counter[currentWindowStart]

7. if estimatedCount + 1 > limit: rechazar con 429
8. else: counter[currentWindowStart]++; permitir
```

**Ejemplo numérico (del libro, pág 62):**
- Límite: 7 req/min.
- Ventana anterior (minuto previo): 5 requests.
- Estamos al 30% de la ventana actual: `fraction_prev = 1 - 0.30 = 0.70`.
- Ventana actual: 3 requests.
- `estimate = 5 × 0.70 + 3 = 3.5 + 3 = 6.5` → se redondea a 6.
- 6 < 7 → request pasa.

**La intuición de la interpolación:**

La ventana anterior representa "carga reciente". Cuanto más avanzamos en la ventana actual, menos "pesa" la ventana anterior (porque sus requests ya están lejos en el tiempo). Si estamos al 90% de la ventana actual, los requests del minuto anterior están casi fuera de cualquier ventana deslizante → peso de 10%.

Esto asume distribución uniforme de requests en la ventana anterior — el mismo supuesto que acepta Cloudflare.

**Pros:**
- **O(1) memoria**: 2 contadores por key (ventana actual + anterior).
- **Sin edge case de borde**: la interpolación suaviza la transición.
- **Matemática explicable en 60 segundos**: la fórmula tiene 2 variables y una multiplicación.
- **Precisión alta**: Cloudflare reporta ~0.003% de requests incorrectamente limitados o permitidos entre 400 millones (ref: cap 4, pie de página [10]).

**Contras:**
- Aproximación, no exacto: asume requests uniformes en la ventana anterior.
- Levemente más complejo que fixed window counter.

---

## Decisión: Sliding Window Counter

Es el mejor trade-off entre los cinco algoritmos para este challenge específico:

| Criterio | Token Bucket | Fixed Window | Sliding Log | **Sliding Counter** |
|---|---|---|---|---|
| O(1) memoria | ✅ | ✅ | ❌ | ✅ |
| Sin edge case de borde | ✅ | ❌ | ✅ | ✅ |
| Matemática explicable | Moderada | Simple | Moderada | **Simple** |
| Precisión | Alta | Media | Exacta | **Alta (~99.997%)** |
| Usado en producción por | Amazon, Stripe | — | — | **Cloudflare** |

---

## Invariantes que el test suite debe verificar

```
1. Exactamente `limit` requests pasan en cualquier ventana de 60s.
2. El request número `limit + 1` recibe 429.
3. Transcurrida una ventana completa, el contador se resetea y se pueden enviar `limit` requests nuevos.
4. A mitad de ventana (t = 30s), la interpolación con ventana anterior produce el conteo correcto.
5. Bajo concurrencia (50 threads simultáneos), exactamente `limit` (±1) requests pasan.
```

---

## Consecuencias

**Positivas:**
- Código del algoritmo ~30 líneas, completamente explicable.
- Tests pueden verificar la fórmula matemáticamente, no solo el comportamiento observable.
- Respuesta sólida a "¿por qué sliding window y no token bucket?".

**Negativas / trade-offs aceptados:**
- No soporta burst como token bucket (no hay "créditos acumulados").
- Error del ~0.003% en bordes de ventana — aceptado y documentado.

---

## Resumen para la entrevista

> "Elegí Sliding Window Counter porque resuelve el edge case del fixed window con O(1) memoria. La fórmula es simple: tomo el conteo de la ventana anterior, lo peso por la fracción que aún es relevante, y lo sumo al conteo de la ventana actual. Si ese estimado supera el límite, bloqueo. Es la misma aproximación que usa Cloudflare, y el error es ~0.003%."
