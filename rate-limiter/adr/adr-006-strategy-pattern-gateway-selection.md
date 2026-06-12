# ADR-006: Strategy Pattern para selección de gateway de notificaciones

**Fecha**: 2026-06-11  
**Estado**: Aceptado

---

## Contexto

El servicio soporta cuatro canales de notificación: SMS, EMAIL, CHAT y PUSH. Cada canal tiene su propia API externa (Twilio, Gmail, Telegram, Firebase). La capa de aplicación necesita despachar un `NotificationRequest` al gateway correcto según el tipo.

El problema de diseño es: ¿cómo selecciona `SendNotificationUseCase` qué gateway invocar, y cómo agregamos un quinto canal mañana sin modificar código existente?

---

## Decisión

**Usar el patrón Strategy via polimorfismo + inyección de lista.**

Cada gateway implementa el out-port `SendNotificationOut`, que incluye:

```java
boolean supports(NotificationType type);
void send(NotificationRequest request);
```

`SendNotificationUseCase` recibe `List<SendNotificationOut>` por constructor injection y delega al primero que retorne `supports() == true`:

```java
SendNotificationOut gateway = gateways.stream()
    .filter(g -> g.supports(request.type()))
    .findFirst()
    .orElseThrow(...);
gateway.send(request);
```

Spring auto-descubre los beans via `@Component` — el use case no conoce las implementaciones concretas.

---

## Alternativas evaluadas

### Switch/if sobre NotificationType en el use case

```java
switch (request.type()) {
    case SMS   -> twilioSmsGateway.send(request);
    case EMAIL -> gmailEmailGateway.send(request);
    // ...
}
```

**Por qué no elegida:**
- Viola OCP: agregar un canal nuevo requiere modificar `SendNotificationUseCase`.
- El use case acumula conocimiento de cada implementación concreta — acoplamiento innecesario.
- Fuerza inyectar todos los gateways como dependencias explícitas; la firma del constructor crece con cada canal.

### Map<NotificationType, SendNotificationOut> en @Configuration

```java
@Bean
Map<NotificationType, SendNotificationOut> gatewayRegistry(
        TwilioSmsGateway sms, GmailEmailGateway email, ...) {
    return Map.of(SMS, sms, EMAIL, email, ...);
}
```

El use case recibe el mapa y hace `gateways.get(request.type())`.

**Por qué no elegida:**
- Válida, pero el wiring explícito en `@Configuration` replica el problema del switch: cada canal nuevo requiere tocar el bean factory.
- La lógica de "qué tipo soporta cada gateway" vive en config, no en el gateway — responsabilidad mal ubicada.
- **Cuándo preferirla**: si se necesita orden garantizado de resolución, fallback encadenado, o múltiples gateways por tipo con lógica de selección compleja. Para ese caso el mapa es más explícito y controlable.

### Anotación @Qualifier por tipo

Inyectar el gateway correcto directamente en el controller o use case con `@Qualifier("smsGateway")`.

**Por qué no elegida:**
- El caller necesita conocer el nombre del qualifier → acoplamiento a la implementación.
- No escala: el controller necesitaría cuatro dependencias inyectadas y lógica de despacho propia.

---

## Consecuencias

**Positivas:**
- Agregar un canal nuevo = crear una clase `@Component` que implemente `SendNotificationOut`. Cero cambios en el use case.
- `supports()` es la única fuente de verdad sobre qué tipo maneja cada gateway — el conocimiento está donde corresponde.
- `SendNotificationUseCase` es testeable con mocks simples de `SendNotificationOut`; no depende de ningún gateway concreto.
- Alineado con Hexagonal: el dominio define el contrato, infraestructura lo implementa.

**Negativas / trade-offs aceptados:**
- Si dos gateways declaran `supports(SMS) == true`, `findFirst()` gana según orden de inyección de Spring — comportamiento no determinista. Mitigación: cada tipo debe tener exactamente un gateway registrado; el `orElseThrow` detecta la ausencia, pero no el duplicado. Si se necesita detectar duplicados → validar en `@PostConstruct`.
- La resolución es O(n) sobre el número de gateways. Irrelevante en la práctica (n ≤ 10), pero si escala a cientos de canales, un `Map<NotificationType, SendNotificationOut>` construido al inicio es más eficiente.

---

## Resumen para la entrevista

> "Usé el patrón Strategy con polimorfismo y lista inyectada por Spring. Cada gateway sabe qué tipo soporta via `supports()`. El use case no conoce ninguna implementación concreta — solo itera y delega. Para agregar un canal nuevo, creo una clase con `@Component` y listo. La alternativa más eficiente para escala sería un `Map<NotificationType, SendNotificationOut>` construido una vez en startup, pero para cuatro canales el tradeoff no justifica la complejidad adicional."
