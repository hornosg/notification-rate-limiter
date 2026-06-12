---
name: hexagonal-ddd
description: Hexagonal Architecture + DDD for Java Spring Boot. Enforces zero framework coupling in domain/application layers. Spring only in infrastructure. Covers structure, naming, code patterns, and anti-patterns.
version: "1.0"
triggers:
  - "hexagonal"
  - "arquitectura hexagonal"
  - "ddd"
  - "domain driven"
  - "port and adapter"
  - "bounded context"
  - "create use case"
  - "domain model"
  - "aggregate"
  - "value object"
---

# Hexagonal Architecture + DDD — Java Spring Boot

**Core rule**: Domain and Application layers are pure Java. Zero Spring/JPA/Lombok/Jackson imports outside `infrastructure/`. The framework is a detail — only adapters know about it.

---

## Package Structure

```
[bounded-context]/
 ├── domain/                        # Pure business logic — no framework imports
 │   ├── model/                     # Entities, Aggregates, Value Objects
 │   ├── service/                   # Domain Services (stateless business logic)
 │   ├── event/                     # Domain Events
 │   ├── exception/                 # Domain-specific exceptions
 │   └── port/
 │       ├── inbound/               # Use Case interfaces (what domain exposes)
 │       └── outbound/
 │           ├── repository/        # Persistence contracts
 │           ├── gateway/           # External API contracts
 │           ├── event/             # Event publishing/subscribing contracts
 │           └── file/              # File handling contracts
 │
 ├── application/                   # Use case orchestration — no framework imports
 │   ├── usecase/                   # Implements inbound ports
 │   ├── dto/
 │   │   ├── request/               # Input DTOs
 │   │   └── response/              # Output DTOs
 │   └── handler/                   # Application Event Handlers (reacts to domain events)
 │
 └── infrastructure/                # Spring Boot, JPA, HTTP clients, Kafka — ALL framework here
     ├── controller/                # REST controllers (driving adapters)
     ├── adapter/
     │   ├── repository/            # JPA/JDBC implementations of outbound repository ports
     │   ├── gateway/               # HTTP/gRPC client implementations
     │   ├── event/
     │   │   ├── publisher/         # Kafka/RabbitMQ publishers
     │   │   └── subscriber/        # Event consumers
     │   └── file/
     │       ├── export/            # CSV, PDF generation
     │       └── storage/           # S3, filesystem
     ├── persistence/
     │   ├── model/                 # JPA @Entity / @Document classes
     │   └── mapper/                # Maps persistence model ↔ domain model
     ├── event/                     # Event bus configuration
     └── config/                    # Spring @Configuration classes
```

---

## Layer Rules

### domain/ — Zero framework, pure Java

**Allowed**: `java.*`, `java.util.*`, other domain classes  
**Forbidden**: `org.springframework.*`, `jakarta.persistence.*`, `lombok.*`, `com.fasterxml.jackson.*`

```java
// domain/model/Product.java
public class Product {
    private final ProductId id;
    private ProductName name;
    private Money price;

    public Product(ProductId id, ProductName name, Money price) {
        Objects.requireNonNull(id, "ProductId required");
        Objects.requireNonNull(name, "ProductName required");
        Objects.requireNonNull(price, "Price required");
        this.id = id;
        this.name = name;
        this.price = price;
    }

    public void applyDiscount(Percentage discount) {
        this.price = price.applyDiscount(discount);
    }

    // getters only — no setters on aggregates
}
```

```java
// domain/model/ProductId.java — Value Object
public record ProductId(UUID value) {
    public ProductId {
        Objects.requireNonNull(value, "ProductId value required");
    }
    public static ProductId generate() { return new ProductId(UUID.randomUUID()); }
    public static ProductId of(String value) { return new ProductId(UUID.fromString(value)); }
}
```

```java
// domain/port/inbound/CreateProductUseCase.java
public interface CreateProductUseCase {
    ProductResponse execute(CreateProductRequest request);
}
```

```java
// domain/port/outbound/repository/ProductRepository.java
public interface ProductRepository {
    void save(Product product);
    Optional<Product> findById(ProductId id);
    boolean existsByName(ProductName name);
}
```

---

### application/ — Orchestration, still no framework

**Allowed**: domain classes, application DTOs  
**Forbidden**: `org.springframework.*`, `jakarta.*`, `lombok.*`  
**Note**: `@Transactional` is the ONE tolerated Spring annotation here — use sparingly.

```java
// application/usecase/CreateProductUseCaseImpl.java
public class CreateProductUseCaseImpl implements CreateProductUseCase {

    private final ProductRepository productRepository;
    private final EventPublisher eventPublisher;

    public CreateProductUseCaseImpl(ProductRepository productRepository,
                                    EventPublisher eventPublisher) {
        this.productRepository = productRepository;
        this.eventPublisher = eventPublisher;
    }

    @Override
    public ProductResponse execute(CreateProductRequest request) {
        var name = new ProductName(request.name());
        if (productRepository.existsByName(name)) {
            throw new ProductAlreadyExistsException(name);
        }
        var product = new Product(ProductId.generate(), name, Money.of(request.price(), request.currency()));
        productRepository.save(product);
        eventPublisher.publish(new ProductCreatedEvent(product.getId(), product.getName()));
        return ProductResponse.from(product);
    }
}
```

---

### infrastructure/ — Spring Boot lives here

Controllers are thin — validate input, delegate to use case, map response.

```java
// infrastructure/controller/ProductController.java
@RestController
@RequestMapping("/api/v1/products")
@RequiredArgsConstructor
public class ProductController {
    private final CreateProductUseCase createProductUseCase;

    @PostMapping
    public ResponseEntity<ProductResponse> create(@Valid @RequestBody CreateProductHttpRequest request) {
        var response = createProductUseCase.execute(request.toApplicationRequest());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
```

Spring wiring — register use case impl as bean:

```java
// infrastructure/config/ProductConfig.java
@Configuration
public class ProductConfig {
    @Bean
    public CreateProductUseCase createProductUseCase(ProductRepository repo, EventPublisher pub) {
        return new CreateProductUseCaseImpl(repo, pub);
    }
}
```

---

## Naming Conventions

| Concept              | Suffix/Pattern                        | Example                              |
|----------------------|---------------------------------------|--------------------------------------|
| Aggregate            | No suffix                             | `Product`, `Order`, `Campaign`       |
| Value Object         | Descriptive noun                      | `ProductId`, `Money`, `Email`        |
| Domain Event         | Past tense + `Event`                  | `ProductCreatedEvent`                |
| Domain Exception     | Context + `Exception`                 | `ProductNotFoundException`           |
| Inbound Port         | Verb + `UseCase`                      | `CreateProductUseCase`               |
| Outbound Port        | Noun + `Repository` / `Gateway`       | `ProductRepository`, `PaymentGateway`|
| Use Case Impl        | UseCase name + `Impl`                 | `CreateProductUseCaseImpl`           |
| Infra Adapter        | Tech + Domain + `Adapter`             | `JpaProductRepositoryAdapter`        |
| Controller           | Domain name + `Controller`            | `ProductController`                  |

---

## Dependency Direction

```
infrastructure → application → domain
     ↑                ↑           ↑
  Spring Boot      Pure Java    Pure Java

Domain defines ports.
Application implements inbound ports, depends on outbound port interfaces.
Infrastructure implements outbound ports, wires everything via @Configuration.
```

**No arrow ever points outward from domain. No arrow from application to infrastructure.**

---

## Anti-Patterns

| Anti-Pattern                                        | Fix                                                     |
|-----------------------------------------------------|---------------------------------------------------------|
| `@Entity` on domain model                           | Separate JPA entity + mapper in `persistence/`          |
| `@Autowired` in use case                            | Constructor injection; no Spring annotations in app/    |
| Business logic in `@RestController`                 | Move to use case; controller delegates only             |
| Domain importing `org.springframework.*`            | Extract to outbound port interface, implement in infra/ |
| Anemic domain model (getters/setters only)          | Business methods on aggregates, not services            |

---

## Testing Strategy

| Layer              | Test Type        | Dependencies              | Spring Context |
|--------------------|------------------|---------------------------|----------------|
| `domain/`          | Unit             | None                      | No             |
| `application/`     | Unit             | Mocked outbound ports     | No             |
| `infrastructure/adapter/` | Integration | Real DB / Testcontainers | Yes            |
| `infrastructure/controller/` | Slice  | MockMvc + mocked use case | `@WebMvcTest` |

Domain and use case tests must run without Spring context. Fast, pure JUnit 5.
