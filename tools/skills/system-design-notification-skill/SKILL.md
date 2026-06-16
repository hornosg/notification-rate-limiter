# Skill: System Design — Notification System (Alex Xu, Cap 10)

Referencia directa del libro. Para usar durante la entrevista o al codear.

---

## Los 3 tipos de notificación — tabla de referencia rápida

| Tipo | Proveedor | Device token / ID | Consideración clave |
|------|-----------|-------------------|---------------------|
| Mobile Push | APNs (iOS), FCM (Android) | Device token | Token se invalida si el usuario desinstala |
| SMS | Twilio, Nexmo | Número de teléfono | Regulación opt-in/out obligatoria |
| Email | Sendgrid, Mailchimp | Dirección email | Mejor para contenido largo, tracking |

---

## Arquitectura — flujo de alto nivel

```
Services (trigger)
    ↓
Notification Servers (API de entrada, validación, enrutamiento)
    ↓
Message Queues (1 queue por tipo: email / SMS / push)
    ↓
Workers (consumen la queue, llaman al proveedor)
    ↓
Proveedores externos (APNs / FCM / Twilio / Sendgrid)
    ↓
Dispositivos / Bandeja de entrada
```

**Por qué colas entre servers y workers**: desacopla el spike de requests del rate límite del proveedor externo. Si FCM está lento, los mensajes esperan en la queue sin bloquear los servicios upstream.

---

## Componentes clave y su responsabilidad

### Notification Servers

```
- Reciben requests de los servicios internos
- Validan: ¿el usuario tiene activas las notificaciones? ¿formato correcto?
- Consultan User Info DB → obtienen device token / email / teléfono
- Consultan Notification Settings DB → ¿el usuario habilitó este tipo?
- Encolan en la queue correcta (topic: email | sms | push-ios | push-android)
```

### Message Queue (1 por tipo)

```
Por qué separar por tipo:
  - Prioridades distintas (SMS más urgente que email marketing)
  - Proveedores distintos → workers distintos
  - Fallo de un proveedor no bloquea los otros tipos
```

### Workers

```
- Consumen de 1 queue
- Llaman al proveedor externo
- Manejan reintentos con backoff exponencial
- Actualizan el estado en Notification Log DB
```

### Notification Log DB

```
Guarda: notification_id, tipo, receptor, status (pending/sent/failed), timestamp, retry_count
Propósito:
  1. Auditoría
  2. Idempotencia (evitar duplicados en retry)
  3. Monitoreo de delivery rate
```

---

## Device Token Management (Push)

```
iOS  → APNs asigna device token al registrarse
Android → FCM asigna registration token

Flujo de registro:
  App arranca → SDK obtiene token → App envía token al backend
  Backend guarda: { user_id, device_token, platform, created_at }

Invalidación:
  - Usuario desinstala → APNs/FCM devuelve error → backend elimina token
  - Usuario cambia de device → nuevo token reemplaza al anterior
```

---

## Reliability — los 3 problemas y sus soluciones

### Problema 1: Lost notifications (worker muere a mitad)

```
Solución: Notification Log DB con status
  Al dequeue → marcar status=processing
  Al confirmar envío con proveedor → marcar status=sent
  Si el worker muere → un job de recovery detecta status=processing viejos → reencola
```

### Problema 2: Duplicate notifications

```
Causa: retry sin idempotencia → el proveedor recibe 2 veces el mismo mensaje

Solución:
  - Generar notification_id único al crear la notificación
  - Antes de enviar al proveedor → verificar en Notification Log si ya está en status=sent
  - Si sí → skip (deduplicación)
  
Realidad del libro: "exactly-once es muy difícil. Accepted: at-least-once + deduplicación."
```

### Problema 3: Notification storms (spike de envíos)

```
Solución: rate limiting por usuario Y por proveedor
  - Por usuario: max N notificaciones por hora del mismo tipo
  - Por proveedor: respetar el rate limit de APNs/FCM/Twilio
  - Queue actúa como buffer natural
```

---

## User Notification Settings — esquema mínimo

```sql
CREATE TABLE notification_settings (
  user_id        UUID,
  channel        VARCHAR(20),  -- email, sms, push
  opt_in         BOOLEAN,
  created_at     TIMESTAMP,
  PRIMARY KEY (user_id, channel)
);
```

**Regla Xu**: siempre verificar opt-in ANTES de encolar. No encolar para después descartar — desperdicia recursos y puede violar regulaciones (GDPR, CAN-SPAM).

---

## Analytics & Monitoring — qué trackear

| Métrica | Descripción |
|---------|-------------|
| `delivery_rate` | sent / total enviados |
| `open_rate` | abiertos / enviados (email/push) |
| `click_rate` | clicks en CTA / enviados |
| `bounce_rate` | rechazados por proveedor / enviados |
| `opt_out_rate` | unsubscribes / enviados |

**Cómo implementarlo**: tracking pixel en email (1x1 png con notification_id en URL), deep link con redirect que registra el click.

---

## Preguntas frecuentes de entrevista y respuestas modelo

**"¿Cómo garantizás que la notificación llegue exactamente una vez?"**
> No lo garantizo exactamente — uso at-least-once con deduplicación por `notification_id`. Exactly-once requeriría transacciones distribuidas entre mi DB y el proveedor externo, que es impracticable. Cloudflare y AWS SQS asumen el mismo trade-off.

**"¿Qué pasa si APNs está caído?"**
> Los mensajes quedan en la push-ios queue. Cuando APNs se recupera, los workers reanudan el consumo. Si la queue tiene TTL configurado y el mensaje expira → se mueve a DLQ para auditoría. El usuario puede no recibir notificaciones time-sensitive — eso es un SLO de disponibilidad que hay que comunicar.

**"¿Cómo manejás un usuario con 5 dispositivos?"**
> La tabla `device_tokens` tiene un registro por (user_id, device_token). Al enviar push, busco todos los tokens activos del usuario y envío a cada uno en paralelo. Si un token retorna `invalid` del proveedor → lo elimino de la tabla.

**"¿Cómo priorizás notificaciones urgentes (OTP) vs marketing?"**
> Queues separadas con workers dedicados y prioridad distinta. OTP va a `queue-sms-high-priority`, campañas de marketing a `queue-email-bulk`. Workers del OTP queue tienen más instancias y menor backoff en retry.

**"¿Cómo escalás el Notification Server?"**
> Stateless → escalo horizontalmente detrás de un load balancer. El estado vive en la DB y las queues. Puedo agregar instancias sin coordinación entre ellas.

---

## Diagrama de datos — tablas mínimas

```
users
  user_id, email, phone

device_tokens
  user_id, device_token, platform (ios|android), active, updated_at

notification_settings
  user_id, channel (email|sms|push), opt_in

notification_log
  notification_id (PK), user_id, type, channel, status, payload, retry_count, created_at, sent_at
```

---

## Checklist de diseño en entrevista (orden Xu)

```
1. Clarificar: ¿qué tipos? ¿soft/hard realtime? ¿escala? ¿opt-out requerido?
2. Diseñar flujo básico: trigger → server → queue → worker → proveedor
3. Agregar reliability: log de notificaciones, retry, deduplicación
4. Agregar user settings: opt-in check antes de encolar
5. Agregar analytics: tracking de delivery/open rate
6. Discutir trade-offs: at-least-once vs exactly-once, latencia vs throughput
```
