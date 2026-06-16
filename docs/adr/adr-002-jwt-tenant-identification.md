# ADR-002: Identificación de tenant/proyecto via JWT

**Fecha**: 2026-06-11  
**Estado**: Aceptado

---

## Contexto

El rate limiter necesita una **clave de rate limiting** por request para saber a qué bucket de contadores asignar cada request. La clave es `tenant + proyecto + path`.

¿De dónde salen `tenant` y `proyecto` en cada request?

---

## Decisión

**Extraer `tenantId` y `projectId` del JWT Bearer token** en el header `Authorization`.

No verificamos la firma del JWT en el rate limiter (eso es responsabilidad del filtro de auth, que va antes). Solo leemos los claims del payload (Base64-decodeable sin clave).

---

## Por qué JWT y no headers ad-hoc

### Opción rechazada: headers explícitos (`X-Tenant-Id`, `X-Project-Id`)

```http
GET /api/notifications
X-Tenant-Id: acme
X-Project-Id: project-a
```

**Por qué no:**
- Cualquier cliente puede forjar estos headers y hacerse pasar por otro tenant.
- En producción, rate limiting por tenant tiene implicaciones de billing/SLA — si un cliente puede mentir su identity, puede consumir la cuota de otro.
- Técnicamente correcto para un demo que no tiene auth, pero difícil de defender en una entrevista si preguntan "¿qué pasa si un cliente pone el header de otro tenant?".

### Opción elegida: JWT claims

```http
GET /api/notifications
Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.eyJ0ZW5hbnRJZCI6ImFjbWUiLCJwcm9qZWN0SWQiOiJwcm9qZWN0LWEifQ.xxx
```

El payload del JWT (parte central, Base64-decoded):
```json
{
  "tenantId": "acme",
  "projectId": "project-a",
  "sub": "user-123",
  "exp": 1686099600
}
```

**Por qué sí:**
- Más realista: en sistemas multi-tenant reales, la identidad viaja en el token.
- El `tenantId` no puede ser forjado (el token está firmado).
- En el contexto del challenge, demuestra que pensamos en producción, no solo en el happy path.
- La extracción de claims es simple: `Base64.decode(jwt.split(".")[1])` → parsear JSON.

---

## Implementación

```java
// En RateLimiterFilter:
String jwt = extractJwt(request); // lee el header Authorization
RateLimitKey key = jwtClaimsExtractor.extract(jwt, request.getRequestURI());
// key = "acme:project-a:/api/notifications"
```

```java
// JwtClaimsExtractor — solo decodifica, no verifica firma
public RateLimitKey extract(String jwt, String path) {
    String payload = jwt.split("\\.")[1];                    // parte central del JWT
    byte[] decoded = Base64.getUrlDecoder().decode(payload); // JWT usa Base64URL
    Map<String, Object> claims = objectMapper.readValue(decoded, Map.class);
    String tenantId = (String) claims.get("tenantId");
    String projectId = (String) claims.get("projectId");
    return new RateLimitKey(tenantId, projectId, path);
}
```

> **Importante**: no verificamos la firma aquí porque asumimos que el filtro de autenticación (que va primero en la cadena) ya la verificó. El rate limiter es un consumidor de identidad, no un verificador de identidad.

---

## Qué pasa si no hay JWT

Si el request no tiene header `Authorization`:
- Opción A: aplicar un límite de "anonymous" global (conservative default).
- Opción B: rechazar con 401.

**Decisión para este challenge**: aplicar límite del tenant `"anonymous"` con la regla más restrictiva. Esto evita que requests sin auth eviten el rate limiting.

---

## Alternativas evaluadas

| Opción | Pros | Contras | Cuándo usarla |
|---|---|---|---|
| Headers explícitos (`X-Tenant-Id`) | Simplicidad extrema, cero parsing | Forgeable, no es producción | Solo en demos internos o con mTLS |
| **JWT claims** | Realista, no forgeable, estándar | Parsing simple pero hay código | Sistemas multi-tenant con auth |
| API Key en header | Simple, usada por muchos (Stripe, Twilio) | Gestión de keys externa | B2B APIs donde el cliente es un sistema |
| OAuth2 / OIDC scopes | Estándar abierto, interoperable | Complejidad alta para un demo | Enterprise con identity provider |

---

## Consecuencias

**Positivas:**
- Respuesta sólida en entrevista: "el tenant viene del token JWT, no de headers que el cliente puede forjar".
- Muestra que pensamos en seguridad sin overengineering.

**Negativas / trade-offs aceptados:**
- Hay que incluir un JWT de prueba en los ejemplos de curl/Postman.
- El `JwtClaimsExtractor` es código propio simple (~10 líneas) — fácil de entender y defender.

---

## Resumen para la entrevista

> "La identidad del tenant viene del JWT porque en un sistema multi-tenant real los headers son forgeables. No verifico la firma en el rate limiter — eso ya lo hizo el filtro de auth anterior. Solo decodifico el payload Base64 y leo los claims. Si no hay token, aplico el límite más restrictivo."
