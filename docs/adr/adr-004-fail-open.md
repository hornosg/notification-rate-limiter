# ADR-004: Fail-open cuando el rate limiter store no está disponible

**Fecha**: 2026-06-11  
**Estado**: Aceptado

---

## Contexto

En producción, el componente que almacena los contadores puede fallar (OOM, excepción no esperada, timeout si es Redis). En ese momento, el `RateLimiterFilter` tiene que tomar una decisión: ¿deja pasar el request o lo bloquea?

Esto se conoce como **fail-open** (deja pasar todo al fallar) vs **fail-closed** (bloquea todo al fallar).

---

## Decisión

**Fail-open**: si el store lanza una excepción al leer/escribir un contador, el filtro deja pasar el request y loguea el error.

```java
@Override
protected void doFilterInternal(HttpServletRequest request,
                                 HttpServletResponse response,
                                 FilterChain chain) throws ServletException, IOException {
    try {
        RateLimitResult result = rateLimiter.check(extractKey(request));
        if (!result.isAllowed()) {
            writeRateLimitResponse(response, result);
            return;
        }
        addRateLimitHeaders(response, result);
    } catch (Exception e) {
        // El store falló. Fail-open: dejamos pasar el request.
        log.error("Rate limiter store error — failing open", e);
        // No hacemos return, seguimos al chain.
    }
    chain.doFilter(request, response);
}
```

---

## Por qué fail-open

### Argumento central: disponibilidad > precisión

El rate limiter es un mecanismo de **protección**, no de **seguridad**. La diferencia:

- **Protección**: prevenir que un sistema se sature. Si el rate limiter falla, el peor caso es que lleguen más requests de los esperados — el sistema puede degradarse, pero sigue funcionando.
- **Seguridad**: controlar acceso a recursos. Si un auth check falla, el peor caso es que un usuario no autorizado acceda — violación de seguridad.

Para protección → fail-open. Para seguridad → fail-closed.

### El costo de fail-closed

Si el store falla y el filtro devuelve 429 a todos los requests:
- El servicio de notificaciones está **efectivamente caído** para todos los tenants.
- Un bug transitorio en el limiter (ej. excepción por un edge case) baja el servicio entero.
- Los clientes reciben 429, asumen que están siendo limitados, retries aumentan la carga → cascade failure.

### El costo de fail-open

Si el store falla y el filtro deja pasar todo:
- Durante el tiempo de falla del store, no hay rate limiting.
- El servicio puede recibir más carga de la esperada.
- Pero: el servicio **sigue disponible** y procesando requests legítimos.
- Mitigación: el log del error alerta al oncall para que revise el store.

### Precedente de la industria

Xu (Cap 4, "High fault tolerance"):
> "If there are any problems with the rate limiter (for example, a cache server goes offline), it does not affect the entire system."

Cloudflare, Stripe, y AWS API Gateway operan fail-open en sus rate limiters: prefieren un periodo de tráfico sin throttling antes que bajar el servicio de cara al cliente.

---

## Alternativas evaluadas

| Comportamiento | Consecuencia del fallo | Cuándo usar |
|---|---|---|
| **Fail-open** (elegida) | Rate limiting temporalmente inactivo | Rate limiting para disponibilidad/protección |
| Fail-closed | Servicio inaccesible durante el fallo | Rate limiting como control de acceso (billing, auth) |
| Fail-silent con métrica | Igual a fail-open, pero emite alerta | Si tienes observabilidad madura |

**Cuándo fail-closed tiene sentido:**
- Rate limiting de billing estricto (API vendida por llamadas).
- Rate limiting de seguridad (prevención de brute force login — si el limiter falla, prefiero bloquear).
- Sistemas financieros donde procesar un request extra tiene costo real.

---

## Consecuencias

**Positivas:**
- Alta disponibilidad del servicio de notificaciones.
- Un fallo del rate limiter no cascade al servicio principal.
- Respuesta defensiva: el log + alerta da tiempo para remediar sin downtime.

**Negativas / trade-offs aceptados:**
- Si el store falla por un periodo largo, el rate limiting no protege al servicio.
- Requiere observabilidad: el log error debe generar una alerta (fuera de scope del challenge, pero documentado).

---

## Resumen para la entrevista

> "Elijo fail-open porque el rate limiter es protección, no control de acceso. Si el store falla, el peor caso es que llegue más tráfico del esperado — el servicio sigue vivo. Con fail-closed, un bug transitorio en el limiter tiraría el servicio entero para todos los tenants. Xu mismo dice en el libro que un problema en el rate limiter no debe afectar al sistema completo."
