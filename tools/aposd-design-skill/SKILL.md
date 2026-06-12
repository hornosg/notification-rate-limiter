# Skill: A Philosophy of Software Design (Ousterhout)

Principios del libro aplicados a este proyecto. Para usar en code review y al diseñar clases.

---

## La tesis central

> "Complexity is anything that makes software hard to understand and modify."
> — Ousterhout, Cap 2

Complejidad no es cantidad de código. Es la dificultad de hacer un cambio. Un sistema puede ser grande y simple, o pequeño y complejo.

**Dos estrategias contra la complejidad:**
1. **Eliminarla**: código más simple y obvio, menos casos especiales.
2. **Encapsularla**: módulos que ocultan su complejidad interna (modular design).

---

## Los 15 principios de diseño (del libro, pag 185)

1. Complexity is incremental — sweat the small stuff.
2. Working code isn't enough.
3. Make continual small investments to improve system design.
4. **Modules should be deep.**
5. Interfaces should make the most common usage as simple as possible.
6. More important for a module to have a simple interface than a simple implementation.
7. **General-purpose modules are deeper.**
8. Separate general-purpose and special-purpose code.
9. Different layers should have different abstractions.
10. **Pull complexity downward.**
11. **Define errors (and special cases) out of existence.**
12. Design it twice.
13. Comments should describe things that are not obvious from the code.
14. Software should be designed for ease of reading, not ease of writing.
15. The increments of software development should be abstractions, not features.

Los **en negrita** son los más relevantes para este challenge.

---

## Deep Modules (principio 4)

**Definición**: interfaz simple, implementación compleja. El módulo oculta su complejidad detrás de una API pequeña.

```
                   ┌─────────────────────┐
Interfaz simple →  │  check(key): Result │  ← una sola función pública
                   ├─────────────────────┤
Implementación     │  interpolación      │
compleja     →     │  ConcurrentHashMap  │
                   │  AtomicLong CAS     │
                   │  ventana anterior   │
                   └─────────────────────┘
```

**Shallow module** (anti-pattern): interfaz casi tan compleja como la implementación. Una clase con 10 métodos de 2 líneas cada uno.

**Red flag**: si alguien tiene que entender la implementación para usar la interfaz → el módulo es shallow.

**Aplicado aquí**: `SlidingWindowRateLimiter.check(RateLimitKey)` → el caller no sabe nada de contadores, ventanas, ni interpolación. Solo recibe un `RateLimitResult`.

---

## Information Hiding (principio del Cap 5)

**Definición**: los detalles que pueden cambiar deben estar ocultos dentro del módulo. Solo se expone lo que el caller necesita para usarlo.

**Qué esconde cada clase en este proyecto:**

| Clase | Lo que oculta |
|---|---|
| `InMemoryRateLimitStore` | Que los contadores son `ConcurrentHashMap<String, ConcurrentHashMap<Long, AtomicLong>>` |
| `SlidingWindowRateLimiter` | Que el algoritmo usa interpolación lineal con dos ventanas |
| `JwtTenantFilter` | Que el payload del JWT es Base64URL → JSON |
| `RateLimiterFilter` | Toda la lógica de rate limiting — el controller no sabe que existe |

**Information leakage** (red flag): si el `Controller` necesita importar `AtomicLong` o saber sobre ventanas → algo está mal.

---

## Pull Complexity Downward (principio 10)

**Definición**: cuando hay complejidad inevitable, empújala hacia el módulo de bajo nivel para simplificar los módulos de alto nivel.

**Correcto** (pull complexity down):
```java
// El caller solo necesita la key — la complejidad de la ventana vive abajo
rateLimiter.check(key);
```

---

## Define Errors Out of Existence (principio 11)

Diseñar la API para que ciertas clases de errores no puedan ocurrir en vez de manejarlos.

```java
// RateLimitResult siempre es un objeto válido — nunca null
// Si store falla → fail-open → resultado = "allowed"
public RateLimitResult check(RateLimitKey key) {
    // nunca retorna null, nunca lanza excepción checked
}
```

---

## Red Flags del libro (pag 186-187)

| Red Flag | Síntoma | Qué buscar en code review |
|---|---|---|
| **Shallow Module** | Interfaz no más simple que implementación | Clase con 10 métodos de 2 líneas |
| **Information Leakage** | Detalles de impl. en múltiples módulos | `AtomicLong` importado en `Controller` |
| **Pass-Through Method** | Método que solo delega sin agregar valor | `getKey()` que llama `store.getKey()` |
| **Repetition** | Mismo código no-trivial repetido | Parsing del JWT en filter Y en controller |
| **Comment Repeats Code** | El comentario dice lo mismo que el código | `// incrementa el counter` sobre `counter.incrementAndGet()` |
| **Vague Name** | Nombre impreciso, no convoca imagen mental | `data`, `info`, `result` sin contexto |
| **Nonobvious Code** | No se puede entender el comportamiento leyendo el código | Expresión matemática sin comentario del por qué |

---

## Qué hace un buen comentario (Cap 13)

**Regla**: comentarios deben describir cosas que **no son obvias del código**.

```java
// ❌ Repite el código — inútil
counter.incrementAndGet(); // incrementa el counter

// ✅ Explica el POR QUÉ — valioso
// La ventana anterior pesa proporcionalmente a cuánto de ella
// cae dentro de la ventana deslizante actual. Si estamos al 70%
// de la ventana actual, solo el 30% de los requests del minuto
// anterior están dentro del rolling window de 60s.
double weight = 1.0 - elapsedFraction;
double estimate = prevCount * weight + currentCount;
```

---

## Checklist pre-submit

- [ ] ¿Cada clase tiene una responsabilidad clara y puede describirse en una oración?
- [ ] ¿El dominio (`domain/`) no importa nada de `infrastructure/`?
- [ ] ¿`RateLimiterFilter` delega toda la lógica al dominio? ¿O tiene lógica de algoritmo?
- [ ] ¿Hay comentarios sobre el POR QUÉ de la interpolación matemática?
- [ ] ¿`RateLimitResult` es siempre un objeto válido? ¿O puede ser null?
- [ ] ¿Hay pass-through methods que solo existen para satisfacer una interfaz sin agregar valor?
