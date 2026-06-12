# Skill: Revisión de Diseño según APOSD (Ousterhout)

> "A Philosophy of Software Design" — principios aplicados a este challenge.
> Usar este checklist antes de hacer PR o al pedir code review.

---

## Principios clave de APOSD aplicados

### 1. Deep Modules
- **Qué es**: interfaz simple, implementación compleja. Ocultar complejidad.
- **Aplicado aquí**: `RateLimiterFilter` expone 1 método `doFilterInternal()`; toda la lógica de sliding window vive detrás de `RateLimiterUseCase.check(key)`.
- **Anti-pattern (shallow module)**: clase con 15 métodos de 3 líneas cada uno.

### 2. Information Hiding
- **Qué es**: no exponer detalles de implementación que podrían cambiar.
- **Aplicado aquí**: el store interno (`ConcurrentHashMap`) no es visible fuera de `InMemoryRateLimitStore`. El algoritmo no sabe si el store es in-memory o Redis.
- **Red flag**: un `Controller` que accede a `ConcurrentHashMap` directamente.

### 3. Different Layer, Different Abstraction
- **Qué es**: cada capa debe agregar abstracción real, no repetir.
- **Aplicado aquí**: `web/` habla de `HttpServletRequest`, `domain/` habla de `RateLimitKey` — abstracciones diferentes.
- **Anti-pattern**: un servicio de dominio que tiene `import jakarta.servlet.*`.

### 4. Define Errors Out of Existence
- **Qué es**: diseñar la API para que los errores no puedan ocurrir, en vez de manejarlos.
- **Aplicado aquí**: `RateLimitResult` siempre retorna un objeto válido (nunca null, nunca throws en el happy path). El filtro nunca tiene que chequear null.

### 5. Avoid Complexity (Tactical vs Strategic Programming)
- **No agregar** clases, abstracciones o configuraciones "por si acaso futuro".
- Cada clase justifica su existencia.

---

## Checklist de Code Review

### Módulos / Clases
- [ ] ¿La interfaz pública es más simple que la implementación? (deep module)
- [ ] ¿El nombre de la clase/método describe qué hace, no cómo?
- [ ] ¿Algún detalle de implementación se filtra hacia afuera?

### Métodos
- [ ] ¿El método tiene un solo propósito claro?
- [ ] ¿Los parámetros son el mínimo necesario?
- [ ] ¿Retorna null? (si sí → considerar Optional o result object)

### Comentarios
- [ ] ¿Los comentarios explican el **por qué**, no el **qué**? (el qué lo dice el código)
- [ ] ¿Cada comentario agrega información que no está en el nombre del método/variable?
- [ ] ¿Hay comentarios copiados por IA sobre cosas obvias? → borrar

### Complejidad
- [ ] ¿Hay abstracción usada solo una vez? → inline
- [ ] ¿Hay código defensivo para casos que no pueden ocurrir?
- [ ] ¿Hay feature flags, backwards-compat shims, o código muerto?

### Tests
- [ ] ¿Los tests del algoritmo core son unit tests puros (sin Spring)?
- [ ] ¿Hay un test de concurrencia que use latch/executor?
- [ ] ¿Hay un test que verifique exactamente el edge case del borde de ventana?
