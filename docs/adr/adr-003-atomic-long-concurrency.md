# ADR-003: AtomicLong vs synchronized para contadores concurrentes

**Fecha**: 2026-06-11  
**Estado**: Aceptado

---

## Contexto

El rate limiter corre en un servidor web con múltiples threads simultáneos. Cuando dos requests llegan al mismo tiempo para el mismo tenant/proyecto, ambos leen y modifican el mismo contador. Esto es una **race condition**.

Hay que elegir el mecanismo de control de concurrencia para incrementar contadores.

---

## El problema concreto

Sin sincronización:

```
Thread A lee counter = 9  (límite = 10)
Thread B lee counter = 9  (límite = 10)
Thread A verifica: 9 < 10 → OK, incrementa → counter = 10
Thread B verifica: 9 < 10 → OK, incrementa → counter = 10  (debería ser 11)
```

Ambos requests pasan cuando solo debería pasar uno. El contador termina en 10, no en 11.

---

## Opciones evaluadas

### Opción A: `synchronized` block

```java
public synchronized long incrementAndCheck(String key, long windowStart, long limit) {
    long current = getCounter(key, windowStart).incrementAndGet();
    return current;
}
```

**Cómo funciona**: un lock de monitor JVM. Solo un thread puede ejecutar el bloque a la vez. Los demás esperan (bloquean).

**Pros:**
- **Exactitud garantizada**: imposible que dos threads lean el mismo valor y ambos pasen.
- Mental model simple: "solo uno entra a la vez".

**Contras:**
- **Bloqueo**: threads esperan. Bajo carga alta (1000 req/s), los threads se acumulan en la cola del lock.
- Un lock global sería cuello de botella. Habría que hacer lock por key (más complejo de implementar correctamente).
- Puede causar deadlocks si se combina con otros locks.

---

### Opción B: `AtomicLong.incrementAndGet()` ← elegida

```java
// En InMemoryRateLimitStore:
ConcurrentHashMap<String, ConcurrentHashMap<Long, AtomicLong>> counters;

public long increment(String key, long windowStart) {
    return counters
        .computeIfAbsent(key, k -> new ConcurrentHashMap<>())
        .computeIfAbsent(windowStart, w -> new AtomicLong(0))
        .incrementAndGet();  // ← atómico via CAS
}
```

**Cómo funciona — CAS (Compare-And-Swap):**

`AtomicLong` usa una instrucción de CPU llamada `CAS` (en x86: `CMPXCHG`). La operación hace:

```
CAS(memoria, valorEsperado, nuevoValor):
  si memoria == valorEsperado:
    memoria = nuevoValor
    return true
  else:
    return false   ← alguien más modificó el valor, reintentar
```

`incrementAndGet()` en código conceptual:
```java
// Esto es lo que hace AtomicLong internamente:
long current;
long next;
do {
    current = get();       // lee el valor actual
    next = current + 1;    // calcula el nuevo valor
} while (!compareAndSet(current, next));  // CAS: si nadie cambió el valor entre read y write, aplica
return next;
```

Si dos threads ejecutan esto simultáneamente:
- Thread A lee 9, calcula 10, intenta CAS(9→10) → **éxito** → counter = 10
- Thread B lee 9, calcula 10, intenta CAS(9→10) → **falla** (ya es 10, no 9) → reintenta: lee 10, calcula 11, CAS(10→11) → **éxito** → counter = 11

El resultado es correcto (11). Sin locks, sin bloqueos.

**Pros:**
- **Lock-free**: threads no se bloquean mutuamente — bajo contención, rendimiento muy superior a `synchronized`.
- **No hay deadlock posible**: no hay locks que adquirir.
- Garantía de progreso: el sistema en su conjunto siempre avanza (aunque un thread individual pueda reintentar).

**Contras:**
- **El peor caso del sliding window**: el sliding window necesita leer la ventana anterior Y escribir en la actual. Son dos operaciones. Entre esas dos operaciones, otro thread puede incrementar el contador de la ventana anterior.
  - Consecuencia: en condiciones de alta concurrencia exactamente en el borde de una ventana, puede pasar 1 request extra.
  - Probabilidad: baja. Ocurre solo si dos threads están exactamente en el borde de ventana simultáneamente.
  - Severidad: baja. Rate limiting tolera ~0.003% de error (Cloudflare lo documenta). No es un sistema de cobros.

---

## Decisión: AtomicLong

**Razón principal**: el rate limiter es un mecanismo de protección aproximado, no una garantía exacta. La fórmula del sliding window ya es una aproximación. Agregar exactitud perfecta a nivel de concurrencia usando `synchronized` no mejora el sistema — lo hace más lento bajo carga sin beneficio real.

La industria usa este enfoque:
- Redis `INCR` es atómico por la arquitectura single-threaded de Redis — el equivalente de CAS en un sistema distribuido.
- Cloudflare documenta y acepta el ~0.003% de error de la ventana deslizante.

**Cuándo usar `synchronized` en cambio**:
- Si el rate limiter controla acceso a recursos de billing (cobros por request).
- Si el cliente del servicio tiene SLAs de exactitud estricta.
- Si la carga es baja y la exactitud importa más que el rendimiento.

---

## Cleanup de contadores viejos — qué es y por qué importa

> Esta sección explica el problema antes de que llegues al código y te preguntes "¿por qué hay un @Scheduled aquí?"

### El problema

El store guarda contadores indexados por `key` + `windowStart` (epoch en segundos redondeado a la ventana):

```
counters = {
  "acme:project-a:/api/notifications": {
    1686000000: AtomicLong(7),   // ventana de hace 10 minutos
    1686000060: AtomicLong(3),   // ventana de hace 9 minutos
    1686000120: AtomicLong(10),  // ventana de hace 8 minutos
    ...
    1686006000: AtomicLong(2),   // ventana actual
  }
}
```

Cada ventana de 60s crea una entrada nueva. Después de que pasa, **nunca más se usa**, pero sigue en memoria.

Con 100 keys distintas y ventanas de 60s → 1440 ventanas/día → **144,000 AtomicLong por día** acumulados en memoria.

### La solución

Un `@Scheduled` que corre cada minuto y limpia entradas cuyo `windowStart` sea anterior a `(now - 2 * windowSize)`. Guardamos la ventana anterior (necesaria para el algoritmo) pero descartamos todo lo más viejo.

```java
@Scheduled(fixedDelay = 60_000) // cada 60 segundos
public void evictExpiredWindows() {
    long cutoff = currentWindowStart() - windowSizeSeconds;
    counters.forEach((key, windows) ->
        windows.keySet().removeIf(windowStart -> windowStart < cutoff)
    );
}
```

**Por qué es el momento correcto para entenderlo**: cuando veas este método en el código, ya sabrás que no es "limpieza por limpieza" — es necesario para evitar un memory leak en una aplicación de larga duración.

---

## Consecuencias

**Positivas:**
- Rendimiento óptimo bajo carga.
- Código más simple que un lock por key.
- `ConcurrentHashMap` + `AtomicLong` es idiomático en Java concurrente.

**Negativas / trade-offs aceptados:**
- ~1 request extra puede pasar en el borde de ventana bajo concurrencia extrema — trade-off documentado y aceptado.

---

## Resumen para la entrevista

> "Uso `AtomicLong.incrementAndGet()` que internamente usa CAS — una instrucción atómica de CPU que garantiza que el incremento sea indivisible sin necesidad de un lock. El trade-off es que entre leer la ventana anterior y escribir en la actual pueden pasar 1-2 requests extra bajo concurrencia extrema, pero eso es el mismo trade-off que acepta Cloudflare en su implementación de sliding window counter. Para rate limiting, esa imprecisión es aceptable."
