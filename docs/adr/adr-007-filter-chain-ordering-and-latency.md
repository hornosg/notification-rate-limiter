# ADR-007: Orden de ejecución de filters y presupuesto de latencia

**Fecha**: 2026-06-12  
**Estado**: Aceptado

## Contexto

El servicio de notificaciones usa dos `OncePerRequestFilter` de Spring como cross-cutting concerns antes de que el request llegue al controller. Es necesario documentar:

1. **Dónde y cómo** se define el orden de ejecución.
2. **Qué garantías** ofrece Spring sobre ese orden.
3. **Cómo medir** que la latencia añadida por los filters no supere un umbral aceptable.

---

## Decisión

### 1. Orden de los filters

| Filter | Anotación | Ubicación en código | Responsabilidad |
|--------|-----------|---------------------|-----------------|
| `JwtTenantFilter` | `@Order(1)` | `notification-service/.../web/filter/JwtTenantFilter.java:34` | Extrae `tenantId`/`projectId` del JWT Bearer token y los setea como request attributes |
| `RateLimiterFilter` | `@Order(2)` | `notification-service/.../web/filter/RateLimiterFilter.java:32` | Lee los attributes, construye `RateLimitKey`, consulta el rate limiter. Si excedido → 429 + short-circuit |

**Flujo:**

```
HTTP Request
  │
  ▼
┌─────────────────────┐
│ JwtTenantFilter (1) │ → Decodifica JWT, setea attributes
│ SIEMPRE continúa    │ → chain.doFilter()
└────────┬────────────┘
         ▼
┌──────────────────────────┐
│ RateLimiterFilter (2)    │ → Consulta rate limiter
│ Permitido → continúa     │ → chain.doFilter() + headers informativos
│ Excedido  → short-circuit│ → return (429 + JSON body)
└────────┬─────────────────┘
         ▼  (solo si permitido)
┌──────────────────────────┐
│ NotificationController   │ → Mapea DTO → dominio, delega a SendNotificationIn
└──────────────────────────┘
```

### 2. Cómo funciona `@Order` en Spring

`@Order` proviene de `org.springframework.core.annotation.Order`. Cuando ambos filters son `@Component`:

- Spring Boot los registra automáticamente como `FilterRegistrationBean` en el `ServletContext`.
- `@Order(n)` define la **prioridad**: menor valor = se ejecuta primero.
- Es declarativo — no requiere `FilterRegistrationBean` explícito.

**Alternativa explícita** (si se necesitara más control):

```java
@Bean
public FilterRegistrationBean<JwtTenantFilter> jwtFilter(JwtTenantFilter filter) {
    var reg = new FilterRegistrationBean<>(filter);
    reg.setOrder(1);
    reg.addUrlPatterns("/api/*");
    return reg;
}
```

Actualmente no es necesario porque `@Order` + `@Component` es suficiente.

**Garantía de Spring**: los filters se ordenan una sola vez al iniciar el `ApplicationContext`. No hay reordenamiento en runtime.

### 3. Presupuesto de latencia

DESIGN.md define: **< 1ms en happy path** (operación 100% en memoria).

#### Operaciones por filter y costo esperado

| Filter | Operación | Complejidad | Costo estimado |
|--------|-----------|-------------|----------------|
| `JwtTenantFilter` | `String.split("\\.")` + `Base64.getUrlDecoder().decode()` + Jackson parse ~50 bytes | O(1) | ~0.05–0.2ms |
| `RateLimiterFilter` | `ConcurrentHashMap.get()` + `AtomicLong.incrementAndGet()` + cálculo sliding window | O(1) | ~0.01–0.1ms |
| **Total cadena filters** | | | **~0.1–0.3ms** |

#### Cómo medir: 3 estrategias

**A. Microbenchmark con JMH (más preciso)**

```java
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@State(Scope.Benchmark)
public class FilterLatencyBenchmark {

    private JwtTenantFilter jwtFilter;
    private RateLimiterFilter rateLimiterFilter;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private FilterChain chain;

    @Setup
    public void setup() {
        // Inicializar filters con dependencias reales (ObjectMapper, RateLimiter)
        // Crear request con JWT válido en Authorization header
    }

    @Benchmark
    public void jwtFilterOnly() throws Exception {
        jwtFilter.doFilter(request, new MockHttpServletResponse(), chain);
    }

    @Benchmark
    public void fullFilterChain() throws Exception {
        jwtFilter.doFilter(request, response, 
            (req, res) -> rateLimiterFilter.doFilter(req, res, (r, s) -> {}));
    }
}
```

Ejecutar: `./mvnw verify -pl rate-limiter -Djmh.include=FilterLatencyBenchmark`

**B. Test de integración con cronómetro (pragmático)**

```java
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class FilterLatencyTest {

    @Autowired TestRestTemplate restTemplate;

    @Test
    void filter_chain_latency_under_10ms() {
        String token = "eyJhbGciOiJub25lIn0.eyJ0ZW5hbnRJZCI6ImFjbWUiLCJwcm9qZWN0SWQiOiJwcm9qLTEifQ.";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);

        // Warm up JIT
        for (int i = 0; i < 100; i++) {
            restTemplate.exchange("/api/v1/notifications", HttpMethod.POST,
                new HttpEntity<>("{\"type\":\"SMS\",\"phoneNumber\":\"+1\",\"body\":\"x\"}", headers),
                String.class);
        }

        // Measure
        long[] latencies = new long[1000];
        for (int i = 0; i < 1000; i++) {
            long start = System.nanoTime();
            restTemplate.exchange("/api/v1/notifications", HttpMethod.POST,
                new HttpEntity<>("{\"type\":\"SMS\",\"phoneNumber\":\"+1\",\"body\":\"x\"}", headers),
                String.class);
            latencies[i] = System.nanoTime() - start;
        }

        // p99 debe ser < 10ms (incluye controller + serialización, no solo filters)
        Arrays.sort(latencies);
        long p99Nanos = latencies[990];
        assertThat(p99Nanos).isLessThan(Duration.ofMillis(10).toNanos());
    }
}
```

**C. Observabilidad en runtime con Micrometer (producción)**

```java
@Component
@Order(0) // antes de todos los filters
public class FilterTimingFilter extends OncePerRequestFilter {

    private final MeterRegistry registry;

    public FilterTimingFilter(MeterRegistry registry) {
        this.registry = registry;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        Timer.Sample sample = Timer.start(registry);
        try {
            chain.doFilter(request, response);
        } finally {
            sample.stop(Timer.builder("http.filter.chain.duration")
                .tag("uri", request.getRequestURI())
                .tag("status", String.valueOf(response.getStatus()))
                .register(registry));
        }
    }
}
```

Dashboard Grafana: `histogram_quantile(0.99, rate(http_filter_chain_duration_seconds_bucket[5m]))` → alerta si p99 > 10ms.

---

## Consecuencias

### Positivas
- Orden explícito con `@Order` — no depende del orden de class scanning.
- Operaciones O(1) en memoria → latencia predecible y constante.
- `OncePerRequestFilter` previene doble ejecución en forwards/includes.
- Short-circuit en `RateLimiterFilter` ahorra ciclos cuando rate limit excedido.

### Negativas / Trade-offs
- `@Order` es implícito — un nuevo developer podría no notar que el orden importa. Mitigado con javadoc explícito ("Filter 1 of 2", "Filter 2 of 2").
- Sin `FilterTimingFilter` en código actual → no hay medición de latencia en runtime. Recomendación: agregar cuando se integre Micrometer/Actuator.

### Invariantes a mantener
- `JwtTenantFilter` **siempre** Order < `RateLimiterFilter` (necesita attributes seteados).
- Ningún filter debe hacer I/O de red (HTTP calls, DB queries) — solo operaciones en memoria.
- Si se agrega un tercer filter, documentar en este ADR y mantener la numeración "Filter N of M" en javadoc.

---

## Referencias
- [Spring Boot Filter Ordering](https://docs.spring.io/spring-boot/reference/web/servlet.html)
- [OncePerRequestFilter javadoc](https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/web/filter/OncePerRequestFilter.html)
- DESIGN.md §2 — Requisito no funcional: latencia < 1ms en happy path
- ADR-003 — Decisión de concurrencia con AtomicLong (impacta latencia de RateLimiterFilter)
