# Rate Limiter 101

Reference: Alex Xu — System Design Interview Vol 1, Cap 4 + notas propias.

---

## 1. Qué es y para qué sirve

**Rate limiter** = mecanismo que controla la tasa de requests que un cliente puede hacer a una API/servicio en una ventana de tiempo.

| Objetivo | Ejemplo concreto |
|---|---|
| **Throttling** | Max 5 req/s por usuario |
| **Protección DoS/DDoS** | Bots no pueden saturar el servicio |
| **Fairness** | Un tenant ruidoso no degrada a otros |
| **Control de costos** | Limitar llamadas a APIs pagas (OpenAI, Twilio) |
| **Compliance / SLA** | Respetar contratos de rate por plan |

Cuando se supera el límite → respuesta `HTTP 429 Too Many Requests`.

---

## 2. Cómo lo plantea Xu (Cap 4)

### 2.1 Requisitos que define

**Funcionales:**
- Limitar requests excesivos con baja latencia añadida.
- Funcionar en entorno distribuido.
- Retornar `HTTP 429` cuando se supera el límite.
- Mostrar headers informativos al cliente.

**No funcionales:**
- Alta disponibilidad (el limiter no puede ser SPOF).
- Baja latencia — no debe ralentizar el happy path.
- Tolerancia a fallos — si el limiter falla, el sistema sigue (fail-open vs fail-closed, trade-off explícito).

### 2.2 Dónde ubicarlo

| Ubicación | Pros | Contras |
|---|---|---|
| **Client-side** | Cero latencia adicional | No confiable — el cliente puede saltarlo |
| **Server-side** (dentro del servicio) | Control total, no requiere infra extra | Cada servicio lo reimplementa |
| **API Gateway / Middleware** (entre cliente y servicios) | Centralizado, reutilizable | Agrega un hop; puede ser SPOF |

**Xu recomienda**: API Gateway para sistemas distribuidos grandes. Para este challenge: **dentro del servicio** (filtro/interceptor Spring) es la opción correcta — es lo que podemos controlar, probar y defender línea a línea.

### 2.3 Algoritmos que propone

#### Token Bucket
- Bucket con capacidad `C`. Se rellenan `R` tokens por segundo.
- Cada request consume 1 token. Si no hay tokens → rechazar.
- **Pros**: suaviza bursts hasta `C`, simple, eficiente en memoria (2 vars: `tokens`, `last_refill`).
- **Contras**: dos parámetros a tunear; burst puede ser impredecible.
- **Usado por**: Amazon, Stripe.

#### Leaky Bucket
- Queue FIFO de tamaño fijo. Requests se procesan a tasa fija.
- Si queue llena → drop.
- **Pros**: output constante (bueno para downstream sensibles a burst).
- **Contras**: requests antiguos en queue pueden expirar; burst no ayuda al usuario.

#### Fixed Window Counter
- Ventana fija (ej. `[00:00, 01:00)`). Contador de requests.
- Si `count >= limit` → rechazar.
- **Pros**: O(1) memoria y tiempo; fácil de entender.
- **Contras**: **edge case crítico** — alguien puede hacer 2× el límite en el borde entre ventanas (50 req al final de minuto N + 50 al inicio de minuto N+1 = 100 req en 2 segundos).

#### Sliding Window Log
- Guarda timestamp de cada request en un log (sorted set).
- Al llegar request: eliminar timestamps fuera de la ventana, contar los que quedan.
- Si `count >= limit` → rechazar.
- **Pros**: precisión exacta, sin edge case de ventana fija.
- **Contras**: **alto consumo de memoria** — el log crece con los requests.

#### Sliding Window Counter (híbrido ★)
- Combina Fixed Window + interpolación:
  `count = count_ventana_actual + count_ventana_anterior × (1 - porción_transcurrida)`
- **Pros**: O(1) memoria como fixed; aproximación muy buena (~0.003% error, según Cloudflare).
- **Contras**: no 100% preciso (aproximación); un poco más complejo de entender.
- **Usado por**: Cloudflare.

### 2.4 Almacenamiento de contadores

| Opción | Pros | Contras |
|---|---|---|
| **In-memory** (HashMap) | Cero latencia, sin deps | No sobrevive restart; no compartido entre nodos |
| **Redis** | Compartido, persistente, operaciones atómicas (`INCR`, `EXPIRE`) | Dep externa; latencia de red |
| **DB relacional** | Familiar | Demasiado lento para rate limiting |

Para este challenge: **in-memory con interfaz abstracta** → swap a Redis sin cambiar lógica de negocio.

### 2.5 Rate Limiter Distribuido — problemas

#### Race Condition
- Dos nodos leen el mismo contador simultáneamente → ambos ven `4`, ambos lo incrementan a `5` → se permite un request extra.
- **Solución Redis**: operación atómica `INCR` o Lua script. En memoria: `AtomicLong` / `synchronized` / `ReentrantLock`.

#### Sincronización entre nodos
- Si cada nodo tiene su propio store → no hay límite global.
- **Solución**: Redis centralizado como fuente de verdad.
- **Alternativa sticky sessions**: pegar cliente a siempre el mismo nodo — no escala bien.

#### Regla de oro Xu: "usar Redis con operaciones atómicas"

---

## 3. Headers HTTP estándar

```
HTTP/1.1 429 Too Many Requests
X-RateLimit-Limit: 100          # límite total configurado
X-RateLimit-Remaining: 0        # requests restantes en la ventana actual
X-RateLimit-Reset: 1686000060   # epoch cuando se resetea el contador
Retry-After: 30                 # segundos hasta poder reintentar
```

Estos headers permiten al cliente (y a Postman/Newman) saber cuándo reintentar sin hacer polling ciego.

---

## 4. Edge Cases críticos a considerar

| Edge Case | Descripción | Cómo manejarlo |
|---|---|---|
| **Borde de ventana (fixed window)** | 2× requests en 2 segundos cruzando ventana | Sliding window counter |
| **Race condition** | Dos threads incrementan simultáneo | `AtomicLong` o `synchronized` |
| **Clock skew distribuido** | Nodos con relojes distintos → ventanas desincronizadas | NTP + tolerancia |
| **Fail-open vs fail-closed** | Si el store falla, ¿permitir o bloquear? | Decisión explícita; fallar-abierto es más common en prod |
| **Burst legítimo** | Usuario con plan premium puede necesitar burst | Token bucket: separar `capacity` de `rate` |
| **Multi-dimensión** | Límite por IP AND por user AND por endpoint | Componer múltiples keys de contador |
| **Warm-up** | Al arrancar, todos los contadores en 0 → spike posible | No issue en stateless; en Redis → counters persisten |

---

## 5. Precisión vs Memoria (resumen)

| Algoritmo | Precisión | Memoria | Burst | Recomendación |
|---|---|---|---|---|
| Token Bucket | Alta | O(1) | Sí | General purpose |
| Leaky Bucket | Alta | O(queue) | No | Output constante |
| Fixed Window | Media (edge case) | O(1) | Sí | No usar solo |
| Sliding Window Log | Exacta | O(requests) | Implícito | Solo si memoria no importa |
| **Sliding Window Counter** | **Alta (~99.97%)** | **O(1)** | **Parcial** | **Mejor trade-off** |

---

## 6. Concurrencia en JVM (relevante para Spring Boot)

- `AtomicLong.incrementAndGet()` → CAS (Compare-And-Swap), no bloquea.
- `synchronized` block → bloquea pero garantiza exclusión mutual.
- `ReentrantLock` → más control (tryLock con timeout, fair mode).
- `ConcurrentHashMap` → operaciones atómicas sobre el map de contadores.

Para este challenge: `ConcurrentHashMap<String, AtomicLong>` como counter store es suficiente y defendible.

---

## 7. Qué el challenge penaliza (anti-patterns a evitar)

1. **Librerías stock** que implementen el algoritmo (Resilience4j `RateLimiter`, Bucket4j, Guava `RateLimiter`) → no puedo defender el código interno.
2. **Código sin entender** → el entrevistador pregunta línea a línea.
3. **AI slop** → comentarios vacíos, código redundante, abstracciones innecesarias.
4. **Tests que no cubren el core** → especialmente concurrencia y edge cases de ventana.
5. **Overengineering** → no agregar Redis si in-memory alcanza para demostrar el concepto.
