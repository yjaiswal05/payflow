# PayFlow – Distributed Payment Processing System
## Engineering Decisions, Architecture Rationale & Interview Preparation

**Project:** PayFlow  
**Current milestone:** Payment Creation API with Idempotency  
**Status:** Foundation and initial payment workflow implemented  
**Primary objective:** Build a reliable, scalable payment processing backend while demonstrating practical knowledge of reactive programming, database design, API engineering, and distributed systems.

---

# 1. Project Overview

PayFlow is a backend payment processing system designed to demonstrate how payment workflows can be implemented reliably in a distributed environment.

The system is being developed incrementally, starting with a Payment API Service and eventually expanding into an asynchronous Payment Worker Service.

The system will simulate payment processing. It will not process real money or integrate with a real payment provider initially.

## 1.1 Problem Statement

Payment systems face several important engineering challenges:

- Clients may retry requests when network connections fail.
- The same payment request may accidentally arrive multiple times.
- Database operations must preserve data consistency.
- Payment processing should continue even when downstream services are temporarily unavailable.
- Events must not be lost between database operations and message publishing.
- Multiple services must communicate reliably.

PayFlow is designed to address these challenges through appropriate backend architecture and reliability patterns.

## 1.2 Planned Architecture

The initial architecture contains two services.

### Payment API Service

Responsibilities:

- Accept payment creation requests.
- Validate incoming data.
- Handle authentication and authorization.
- Prevent duplicate payment creation through idempotency.
- Persist payment records.
- Eventually publish payment events through Kafka using the transactional outbox pattern.

### Payment Worker Service

Responsibilities:

- Consume payment events from Kafka.
- Process payment requests asynchronously.
- Simulate communication with a payment provider.
- Update payment status.
- Handle retries and failures.
- Prevent duplicate event processing.

### Planned technology stack

| Technology | Purpose |
|---|---|
| Java 21 | Backend programming language |
| Spring Boot | Application framework |
| Spring WebFlux | Reactive HTTP processing |
| Spring Data R2DBC | Reactive database access |
| PostgreSQL | Primary relational database |
| Spring Security / JWT | Authentication and authorization |
| Apache Kafka | Asynchronous event communication |
| Redis | Caching and supporting distributed operations |
| Docker | Containerization |
| Kubernetes | Container orchestration |
| AWS | Cloud deployment |
| ELK Stack | Centralized logging |
| Prometheus / Grafana | Metrics and monitoring |

**Important:** The technology stack describes the intended architecture. Not every technology has been implemented yet.

---

# 2. Architecture and Technology Decisions

## Decision 1: Java 21

**Chosen approach:** Java 21.

### Why was it chosen?

- Strong ecosystem for enterprise backend development.
- Excellent integration with Spring Boot.
- Static typing helps catch many errors during compilation.
- Mature concurrency and networking capabilities.
- Long-term support release.
- Relevant to real-world Java backend engineering roles.

### Alternatives considered

**Java 17**
- Mature and widely adopted.
- Strong production support.
- However, Java 21 provides newer language and runtime capabilities.

**Python**
- Faster for certain prototypes.
- Excellent ecosystem for scripting and data processing.
- However, Java is a better fit for the intended Spring-based payment backend and the project's learning objectives.

**Decision rationale:** Java 21 provides a modern, production-relevant Java foundation without introducing an unnecessary language change.

---

## Decision 2: Spring Boot

**Chosen approach:** Spring Boot.

### Why was it chosen?

Spring Boot provides:

- Dependency injection.
- Configuration management.
- REST API development.
- Validation integration.
- Database integration.
- Security integration.
- Monitoring through Actuator.
- Simplified application configuration.

It reduces infrastructure and framework setup so that development can focus on business logic.

### Alternatives considered

**Spring Framework without Spring Boot**

Provides more manual control, but requires additional configuration and setup.

**Quarkus**

A modern Java framework with strong cloud-native capabilities, but would introduce another ecosystem without a clear benefit for this project's goals.

**Decision rationale:** Spring Boot is mature, widely adopted, and directly relevant to the intended backend engineering profile.

---

## Decision 3: Spring WebFlux Instead of Spring MVC

**Chosen approach:** Spring WebFlux.

### Why was it chosen?

WebFlux supports reactive and non-blocking request processing.

In a traditional blocking request model, a thread may remain occupied while waiting for a database or network response.

In a reactive model, the application can represent asynchronous work as a pipeline and avoid blocking a request thread while waiting for supported non-blocking operations.

This is useful for systems that communicate with multiple downstream services and perform asynchronous operations.

### Alternatives considered

**Spring MVC**

- Uses the traditional servlet-based programming model.
- Easier for many developers to understand.
- Works very well for conventional CRUD applications.
- Can also support concurrency through thread pools and asynchronous mechanisms.

**Why MVC was not selected:** The project specifically aims to demonstrate reactive programming and non-blocking I/O.

### Trade-offs

WebFlux introduces additional complexity:

- Developers must understand Mono and Flux.
- Blocking operations can undermine the reactive model.
- Error handling requires familiarity with reactive operators.
- Debugging reactive chains can be more challenging.

**Important interview point:** WebFlux is not automatically faster than Spring MVC. Its advantages depend on workload characteristics, non-blocking dependencies, and concurrency requirements.

---

## Decision 4: Spring Data R2DBC Instead of JPA/Hibernate

**Chosen approach:** Spring Data R2DBC.

### Why was it chosen?

R2DBC provides reactive database connectivity.

It allows the application to interact with relational databases without relying on the traditional blocking JDBC programming model.

This complements Spring WebFlux.

### Alternatives considered

**Spring Data JPA / Hibernate**

- Mature ORM ecosystem.
- Provides entity relationships and advanced ORM capabilities.
- Widely used in enterprise Java applications.
- Normally relies on JDBC, which is blocking.

**JDBC**

- Mature and reliable database connectivity.
- Simpler execution model.
- Blocking database operations.

**Decision rationale:** R2DBC was selected to maintain a consistent reactive programming model from HTTP handling through database access.

### Trade-offs

- R2DBC does not provide the same ORM experience as JPA.
- Some JPA features and ecosystem conveniences are unavailable.
- Developers need to understand reactive database operations.
- Transaction management must be handled using reactive-compatible mechanisms.

---

## Decision 5: PostgreSQL as the Primary Database

**Chosen approach:** PostgreSQL.

### Why was it chosen?

Payment data requires strong consistency and reliable persistence.

PostgreSQL provides:

- ACID transactions.
- Unique constraints.
- Check constraints.
- Relational data modelling.
- Decimal numeric types.
- Indexing.
- Concurrency control.
- Mature transaction management.

### Alternatives considered

**MySQL**

A mature relational database that would also be suitable.

**MongoDB**

A document database that offers flexible document modelling, but the payment data model benefits from relational constraints and transactional guarantees.

**Redis**

Provides fast in-memory operations but should not be the primary source of truth for payment records.

**Decision rationale:** PostgreSQL provides the relational integrity and transactional capabilities required for the payment domain.

---

# 3. Database Design Decisions

## Decision 6: Payment Table Design

The initial payment table contains the following fields:

| Column | Purpose |
|---|---|
| id | Unique payment identifier |
| order_id | Reference to the order |
| user_id | Reference to the customer |
| amount | Payment amount |
| currency | Three-letter currency code |
| status | Current payment status |
| created_at | Creation timestamp |
| updated_at | Last update timestamp |
| version | Optimistic locking version |
| idempotency_key | Unique identifier for a payment request |

### Why UUID for the payment ID?

UUIDs provide globally unique identifiers without requiring a central sequence generator.

Alternatives:

- Auto-incrementing integer IDs.
- Database-generated sequences.
- Distributed ID generation systems such as Snowflake.

UUIDs were selected because they are convenient for distributed services and do not expose sequential database identifiers.

Trade-off: UUIDs consume more storage than integer identifiers and may have different indexing characteristics.

### Why BigDecimal and NUMERIC instead of float or double?

Money requires precise decimal representation.

Floating-point types can introduce representation and rounding errors.

For example, binary floating-point arithmetic cannot represent every decimal fraction exactly.

BigDecimal in Java and NUMERIC in PostgreSQL are therefore appropriate choices for financial amounts.

### Why Instant and TIMESTAMPTZ?

Instant represents a moment on the UTC timeline.

PostgreSQL TIMESTAMPTZ stores a timestamp with time-zone-aware conversion semantics.

This avoids relying on the server's local timezone and makes timestamps easier to compare across distributed services.

### Why database constraints?

The database contains constraints such as:

- Payment amount must be greater than zero.
- Payment status must belong to the allowed set.
- Required columns cannot be null.

Validation in Java improves API usability, but database constraints protect data integrity even when records are written through other paths.

### Alternatives considered

Relying entirely on Java validation was rejected because application-level validation alone cannot guarantee database integrity.

---

## Decision 7: Payment Status Model

The initial payment statuses are:

| Status | Meaning |
|---|---|
| PENDING | Payment has been created but not processed |
| PROCESSING | Payment processing has started |
| SUCCESS | Payment processing succeeded |
| FAILED | Payment processing failed |

### Why start with PENDING?

Creating a payment record and processing a payment are separate responsibilities.

The API initially records the payment request. An asynchronous worker will eventually perform the actual processing.

This separation allows the API to accept requests without waiting for downstream payment processing.

### Important distinction

HTTP request success does not mean the payment itself succeeded.

A response with HTTP 201 and payment status PENDING means the payment request was successfully created, not that money was transferred.

---

## Decision 8: Optimistic Locking Using @Version

**Chosen approach:** Spring Data's @Version annotation with a Long field.

### Why was it chosen?

When multiple operations attempt to update the same record, optimistic locking helps detect conflicting updates.

The version value changes as updates are successfully applied.

For example:

- New payment: version 0.
- First successful update: version 1.
- Second successful update: version 2.

If an update is attempted using a stale version, optimistic locking can prevent the update from silently overwriting newer data.

### Alternative: Pessimistic locking

Pessimistic locking locks database records during transactions.

It can prevent conflicting updates but may introduce:

- Lock contention.
- Reduced concurrency.
- Deadlocks.
- Longer transaction duration.

**Decision rationale:** Optimistic locking is a reasonable starting point for a system where conflicting updates are expected to be relatively uncommon.

**Current implementation note:** The version column exists and initial creation has been verified with version 0. Concurrent update behaviour has not yet been tested.

---

# 4. Reactive Programming and Application Structure

## Decision 9: Mono and Flux

Spring WebFlux and Spring Data R2DBC use Project Reactor types.

### Mono

Represents an asynchronous result containing zero or one item.

Examples:
- Find one payment.
- Create one payment.
- Retrieve one user.

### Flux

Represents an asynchronous sequence of zero or more items.

Examples:
- Find all payments for a user.
- Retrieve multiple payments for an order.

### Why not return ordinary objects and lists?

Reactive return types allow asynchronous operations to be composed without blocking the calling thread.

They also provide operators for transformation, error handling, and combining asynchronous operations.

### Important operators used in the project

| Operator | Purpose |
|---|---|
| map | Transform an emitted value |
| flatMap | Compose another asynchronous operation |
| switchIfEmpty | Provide an alternative when no item is emitted |
| onErrorResume | Recover from a specified error |
| defer | Delay creation of a publisher until subscription |

### Important interview point

Calling subscribe() or block() inside normal service/controller code is generally discouraged because it can break the intended reactive execution model.

The framework manages subscription to the returned publisher.

---

## Decision 10: Layered Architecture

The application currently separates responsibilities into:

- Controller
- Service
- Repository
- Entity
- DTO
- Exception handling

### Why was this structure chosen?

**Controller**

Handles HTTP concerns:
- Request mapping.
- Header extraction.
- Request validation.
- HTTP response construction.

**Service**

Contains business logic:
- Payment creation.
- Idempotency checks.
- Duplicate request resolution.

**Repository**

Handles database access.

**Entity**

Represents the persisted payment record.

**DTO**

Defines the API request and response structures.

**Exception handler**

Maps application exceptions to HTTP responses.

### Alternative: Put all logic in the controller

Rejected because controllers would become difficult to maintain, test, and reuse.

### Alternative: A highly elaborate clean architecture from day one

Not selected because the project is being built incrementally. Additional architectural layers should be introduced when they solve a real problem.

---

# 5. API Design Decisions

## Decision 11: Request and Response DTOs

The API uses separate request and response DTOs.

### Why?

Database entities should not automatically become public API contracts.

DTOs allow us to:

- Control which fields clients can submit.
- Prevent accidental exposure of internal fields.
- Validate input.
- Change database design without unnecessarily changing the API.
- Keep API responses stable.

### Alternatives considered

**Expose the Payment entity directly**

Simpler initially, but couples the database model to the API and can expose internal fields such as version.

**Decision rationale:** Separate DTOs provide better encapsulation and control.

## Decision 12: Bean Validation

The payment request validates:

- Order ID must not be blank.
- Order ID must have a maximum length.
- User ID must not be null.
- Amount must be at least 0.01.
- Currency must contain three uppercase letters.

### Why?

Invalid data should be rejected before reaching business logic and database operations.

### Alternative: Manual validation inside the service

Rejected because Bean Validation provides a declarative and reusable validation mechanism.

**Limitation:** Three uppercase letters do not prove that a currency is supported. A currency allowlist or ISO 4217 validation should be added later.

## Decision 13: HTTP 201 Created

**Chosen approach:** HTTP 201 for successful payment creation.

### Why?

The request creates a new payment resource.

HTTP 201 communicates that a resource was successfully created.

### Alternatives

**HTTP 200 OK**

Suitable for successful operations that do not necessarily create a resource, or for returning an existing representation.

**HTTP 202 Accepted**

Suitable when a request has been accepted for processing but the resource creation/processing semantics are asynchronous.

**Current design:** The controller returns 201 for both new payments and matching idempotent replays. This is a deliberate API behaviour for now, although an alternative is to return 200 for replays or preserve the original response semantics.

### Important distinction

HTTP 201 indicates resource creation. It does not indicate successful payment processing.

---

# 6. Idempotency: Most Important Implemented Reliability Feature

## Decision 14: Idempotency-Key Header

**Chosen approach:** Clients send a unique Idempotency-Key in the HTTP request header.

Example conceptual value:

pay-order-1001-attempt-1

### Why?

Networks are unreliable.

A client may send a request successfully while failing to receive the response.

It may retry the request because it cannot determine whether the first request succeeded.

Without idempotency, the retry may create a second payment.

With idempotency, the same logical request returns the existing payment.

### Alternatives considered

**Use orderId as the idempotency key**

Rejected because an order may legitimately have multiple payment attempts.

**Use userId and amount**

Rejected because multiple legitimate payments can have the same user and amount.

**Use an in-memory HashMap**

Rejected because:
- Data disappears after application restart.
- Multiple service instances do not share the same state.
- Concurrent operations across instances cannot be reliably coordinated.

**Use a database-backed key**

Selected because PostgreSQL provides persistent storage and unique constraints.

---

## Decision 15: Store Idempotency Key in the Payments Table

**Chosen approach:** Add idempotency_key to the payments table.

### Why?

The initial implementation is simple and keeps the idempotency key directly associated with its payment.

A unique partial index protects non-null keys from duplication.

### Alternative: Separate idempotency table

A separate table could store:

- Idempotency key.
- Request fingerprint.
- Processing status.
- Response snapshot.
- Expiration timestamp.
- Associated payment ID.

This approach offers more flexibility for production systems, especially when idempotency needs to cover long-running operations or multiple resource types.

### Why it was not selected initially

The current project only needs idempotency for payment creation.

A separate table would introduce additional schema and transaction complexity before the need is established.

**Trade-off:** The payment table approach is appropriate for the current learning milestone but is not necessarily the final design for a large payment platform.

---

## Decision 16: Unique PostgreSQL Index

The database has a unique partial index on idempotency_key, applying only when the value is non-null.

### Why?

A Java lookup alone cannot prevent simultaneous requests from inserting the same key.

Consider:

1. Request A searches for the key.
2. Request B searches for the same key.
3. Both find no existing record.
4. Both attempt to insert.

Without a database constraint, duplicate records could be created.

The unique index ensures that PostgreSQL permits only one record with a given non-null key.

### Alternative: Application-level duplicate check only

Rejected because two requests can pass the check simultaneously.

**Key lesson:** Application checks improve the user experience; database constraints enforce integrity.

---

## Decision 17: Compare Request Payloads

An idempotency key must not be reused for a different payment request.

The current implementation compares:

- orderId
- userId
- amount
- currency

BigDecimal values are compared using compareTo(), not equals().

### Why compareTo()?

BigDecimal equals() considers both numeric value and scale.

For example, 499.99 and 499.990 are numerically equivalent but may not be equal according to equals().

compareTo() checks numerical equality.

### Alternative: Hash the complete request

A normalized request fingerprint could be calculated and stored.

This becomes useful when request payloads contain many fields.

The current explicit comparison is easier to understand and appropriate for the small initial request DTO.

---

## Decision 18: Handle Concurrent Duplicate Inserts

The service first searches for an existing idempotency key.

If none exists, it attempts to save the payment.

If the database rejects the insert with Spring's DuplicateKeyException, the service retrieves the existing payment and compares the request details.

### Why?

The unique database index handles the race condition.

The service then converts that database-level conflict into the correct business behaviour:

- Matching request: return the existing payment.
- Different request: return HTTP 409 Conflict.
- No existing record found: propagate the original exception.

### Alternative: Synchronization or Java locks

Rejected because Java locks are local to a particular application instance.

They cannot coordinate multiple independently running service instances.

### Important implementation limitation

The current exception recovery depends on the R2DBC driver and Spring exception translation surfacing the unique constraint violation as DuplicateKeyException.

This behaviour should be verified using integration tests, especially under concurrent requests.

---

## Decision 19: HTTP 409 Conflict

**Chosen approach:** Return HTTP 409 when an idempotency key is reused with different payment details.

### Why?

The request conflicts with an existing resource association.

The key already identifies a different payment request.

### Alternative: HTTP 400 Bad Request

400 could describe invalid client input, but 409 communicates the conflict more precisely.

### Current exception architecture

A custom PaymentIdempotencyConflictException represents the business conflict.

A global REST controller advice maps it to HTTP 409.

This keeps HTTP response handling separate from service business logic.

---

# 7. Current Request Lifecycle

The current payment creation flow is:

1. Client sends POST /api/v1/payments.
2. Client includes an Idempotency-Key header.
3. Spring validates the request DTO.
4. Controller extracts the request fields and idempotency key.
5. Controller calls PaymentService.
6. Service searches PostgreSQL for the idempotency key.
7. If a matching payment exists, it is returned.
8. If the key exists with different details, a conflict exception is raised.
9. If the key does not exist, a new Payment entity is created.
10. PaymentRepository persists the payment through R2DBC.
11. If a concurrent insert wins the unique-index race, the service retrieves the existing payment.
12. Controller converts the entity into PaymentResponse.
13. Client receives the response.

The current system persists a payment with PENDING status. Actual payment processing is not implemented yet.

---

# 8. Testing Completed

The following behaviour has been tested manually using API requests and PostgreSQL queries.

| Test | Expected behaviour | Result |
|---|---|---|
| First payment request | 201 Created | Passed |
| Repeat same key and payload | Existing payment returned | Passed |
| Same key, changed amount | 409 Conflict | Passed |
| New idempotency key | New payment created | Passed |
| Database version on creation | Version 0 | Passed |
| Database persistence | Payment record exists | Passed |

### What these tests demonstrate

- API and database connectivity.
- Successful payment persistence.
- Request validation and response mapping.
- Idempotent replay behaviour.
- Conflict detection.
- Database uniqueness enforcement in the duplicate-key handling path.

### What has not yet been proven

Manual sequential tests do not establish that concurrent requests are handled correctly under load.

Additional tests should cover:

- Simultaneous requests using the same key.
- Application restart and retry.
- Database connectivity failures.
- Duplicate-key exception translation.
- Database transaction rollback.
- Optimistic locking during simultaneous updates.

---

# 9. Important Architecture Decisions Still to Implement

These are future milestones, not completed features.

## 9.1 Spring Security and JWT

The current request DTO accepts userId from the client.

This is acceptable for the initial prototype, but not the desired final security model.

After authentication is introduced, userId should be derived from the authenticated principal.

The server must not trust a client-provided user ID as proof of identity.

## 9.2 Transactional Outbox Pattern

Problem:

A payment may be saved in PostgreSQL while Kafka is unavailable.

If the application saves the payment and separately publishes an event, the two operations can become inconsistent.

Planned solution:

Persist the payment and an outbox event in the same database transaction.

A separate publisher will read pending outbox records and publish them to Kafka.

This ensures that the event is durably recorded alongside the payment.

## 9.3 Apache Kafka

Kafka will provide asynchronous communication between the Payment API Service and Payment Worker Service.

Planned event:

PAYMENT_CREATED

The payment ID will be used as the Kafka message key to preserve partition ordering for events associated with the same payment.

## 9.4 Worker Reliability

Planned capabilities:

- Event consumption.
- Duplicate event detection.
- Retry handling.
- Dead-letter topic.
- Consumer offset management.
- Payment state transitions.
- Simulated provider communication.

## 9.5 Redis

Redis may support caching and distributed rate limiting.

It will not become the source of truth for payment records.

## 9.6 Observability

ELK, Prometheus, and Grafana will help monitor:

- Request failures.
- Payment processing latency.
- Kafka consumer lag.
- Retry counts.
- Failed payments.
- Database connection issues.

---

# 10. Technical Trade-offs and Improvements to Discuss in Interviews

The current implementation is a learning-oriented foundation, not a complete production payment platform.

The following improvements should be considered as the system develops.

### A. Database migrations

The current schema was created and altered manually.

A migration tool such as Flyway or Liquibase should manage schema changes in a repeatable, version-controlled manner.

### B. Idempotency key scope

The current unique index applies globally to non-null keys.

A production design may scope keys by merchant, user, or API client, depending on the API contract.

For example, a composite uniqueness constraint could use merchant ID and idempotency key.

### C. Idempotency request fingerprints

A request fingerprint can make request matching more scalable and consistent as the request DTO grows.

Canonicalization must be defined carefully so equivalent requests produce the same fingerprint.

### D. Idempotency expiration

Production systems may define how long idempotency keys remain valid.

The retention period must be aligned with retry policies and payment business requirements.

### E. Transaction boundaries

The upcoming outbox implementation must use a reactive transaction manager.

Payment persistence and outbox persistence must participate in the same transaction.

### F. Payment state transitions

Payment states should be controlled through explicit transition rules.

For example, a payment should not move from SUCCESS back to PENDING without a defined business reason.

### G. Security

Additional controls will be required:

- Authentication.
- Authorization.
- Rate limiting.
- Request size limits.
- Sensitive data handling.
- Audit logging.

### H. Payment provider integration

A real payment provider introduces additional challenges:

- Provider timeouts.
- Ambiguous payment outcomes.
- Webhook signature validation.
- Reconciliation.
- Provider-side idempotency.
- Refund and reversal workflows.

These are outside the current implementation scope.

---

# 11. Interview Questions and Suggested Answers

## Q1. Why did you choose WebFlux instead of Spring MVC?

I chose WebFlux because I wanted to build the application using a non-blocking reactive model. The application is intended to communicate with databases and downstream services asynchronously. WebFlux allows those operations to be composed using Mono and Flux without occupying a request thread while waiting for supported non-blocking operations.

I understand that WebFlux is not automatically faster than MVC. Its benefits depend on the workload and the use of non-blocking dependencies.

## Q2. Why did you choose R2DBC instead of JPA?

R2DBC provides reactive database access and complements WebFlux. Traditional JPA/Hibernate normally uses blocking JDBC. I selected R2DBC to maintain a consistent reactive execution model across the HTTP and database layers.

## Q3. What is idempotency?

Idempotency means that repeating the same logical request produces the same intended effect as performing it once.

In PayFlow, if a client retries a payment creation request with the same idempotency key and the same payload, the system returns the existing payment instead of creating another payment.

## Q4. Why is idempotency important in payment systems?

Network failures can make it unclear whether a payment request succeeded.

A client may retry because it never received the original response.

Without idempotency, the retry could create a duplicate payment.

Idempotency allows safe retries and reduces duplicate payment creation.

## Q5. Why not use orderId as the idempotency key?

An order can have multiple legitimate payment attempts.

For example, a customer may retry a failed payment using a new payment attempt.

Therefore, orderId alone does not uniquely identify a logical payment creation request.

## Q6. Why do you need a unique database index if you already check for an existing key?

A lookup followed by an insert is not atomic.

Two simultaneous requests can both check for the key before either inserts the record.

A unique database index ensures that only one insert succeeds.

The application then retrieves the existing payment after handling the duplicate-key exception.

## Q7. How does your implementation handle simultaneous duplicate requests?

Both requests may initially find no existing payment.

The first request inserts successfully.

The second request encounters a unique constraint violation.

The service catches the duplicate-key exception, retrieves the payment associated with that key, and compares the original request details.

If the details match, it returns the existing payment.

## Q8. Why compare BigDecimal using compareTo()?

BigDecimal.equals() considers scale as well as numerical value.

For example, 499.99 and 499.990 have the same numerical value but different scales.

compareTo() checks numerical equality, which is what we need when comparing payment amounts.

## Q9. What is optimistic locking?

Optimistic locking detects conflicting updates without locking the record for the entire transaction.

Spring Data uses a version field to determine whether the record has changed since it was read.

If another operation updates the record first, a stale update can be rejected instead of silently overwriting newer data.

## Q10. Why use UUID instead of an auto-increment ID?

UUIDs can be generated independently by different application instances and are useful in distributed systems.

They also avoid exposing predictable sequential identifiers.

The trade-off is additional storage and potentially different indexing performance.

## Q11. Why use BigDecimal for payment amounts?

Floating-point types can introduce rounding errors.

BigDecimal provides decimal arithmetic suitable for financial calculations, while PostgreSQL NUMERIC provides corresponding database precision.

## Q12. Why is the payment initially PENDING?

Payment creation and payment processing are separate operations.

The API creates the payment record. An asynchronous worker will eventually process it.

PENDING indicates that the request has been recorded but its outcome is not yet known.

## Q13. Why use HTTP 201 instead of 200?

The API creates a new payment resource, so 201 Created communicates resource creation.

The payment status can still be PENDING because resource creation does not mean payment processing succeeded.

## Q14. What happens if PostgreSQL is unavailable?

The current API cannot persist the payment and therefore cannot successfully complete payment creation.

It should return an appropriate server-side error.

It must not claim that a payment was successfully created when the database operation failed.

## Q15. What is the Transactional Outbox Pattern?

It solves the dual-write problem.

If an application saves data in a database and separately publishes an event to Kafka, one operation may succeed while the other fails.

The outbox pattern saves the business record and an event record in the same database transaction.

A publisher later reads the outbox and sends the event to Kafka.

## Q16. Does Kafka guarantee exactly-once payment processing?

Kafka provides different delivery and transaction guarantees, but those do not automatically make the entire payment workflow exactly once.

A consumer may receive a message more than once.

The application still needs idempotent processing, durable state transitions, and deduplication.

For external payment providers, provider-side idempotency and reconciliation are also important.

## Q17. Why separate the Payment API and Payment Worker?

The API handles incoming requests and persistence, while the worker handles asynchronous processing.

This separation allows each service to scale independently and prevents slow provider operations from directly occupying the API request lifecycle.

## Q18. Why not use Redis as the primary database?

Redis is useful for fast in-memory operations, caching, and coordination.

PostgreSQL provides the relational constraints, durable storage, and transactional capabilities needed for payment records.

Redis should not replace the primary payment database in this design.

---

# 12. How to Explain PayFlow in an Interview

A concise and honest explanation:

"I am building PayFlow, a distributed payment processing system using Java 21, Spring Boot WebFlux, R2DBC, and PostgreSQL.

I started with the payment creation API and designed the database model with financial data precision, payment states, UUID identifiers, and optimistic locking support.

One of the first reliability features I implemented was idempotency. The client sends an Idempotency-Key, and the service checks whether that key has already been used. If the same request is repeated, the existing payment is returned. If the key is reused with different payment details, the API returns HTTP 409.

I also added a unique database index to handle concurrent duplicate requests, rather than relying only on application-level checks.

My next step is implementing the transactional outbox pattern and Kafka-based asynchronous payment processing."

This explanation is accurate for the current implementation and does not claim that the future architecture is already complete.

---

# 13. Current Project Status and Next Milestones

| Milestone | Status |
|---|---|
| Java 21 and Spring Boot setup | Complete |
| WebFlux configuration | Complete |
| PostgreSQL and R2DBC integration | Complete |
| Payment table and entity | Complete |
| Repository implementation | Complete |
| Payment creation API | Complete |
| DTO validation | Complete |
| Optimistic locking field | Implemented; update behaviour not yet tested |
| Idempotency key storage | Complete |
| Duplicate request handling | Manually tested |
| HTTP 409 conflict handling | Complete |
| Git checkpoint | Completed |
| JWT authentication | Not started |
| Database migration tooling | Not started |
| Transactional outbox | Not started |
| Kafka producer | Not started |
| Payment Worker Service | Not started |
| Retry and dead-letter handling | Not started |
| Redis integration | Not started |
| Automated integration tests | Not started |
| Docker and Kubernetes | Not started |
| AWS deployment | Not started |
| Observability | Not started |

---

# 14. Final Engineering Takeaways

The most important lessons from the current PayFlow implementation are:

1. **Correctness before complexity:** Establish a working payment creation flow before introducing distributed infrastructure.
2. **Database constraints matter:** Application-level checks alone cannot protect against concurrent requests.
3. **Idempotency is essential:** Payment APIs must account for network retries and duplicate requests.
4. **Reactive programming requires discipline:** Avoid blocking calls in reactive request pipelines.
5. **Financial data needs precision:** Use decimal representations for monetary values.
6. **Separate responsibilities:** Controllers, services, repositories, entities, and DTOs should have clear roles.
7. **HTTP success is not business success:** A successfully created payment can remain PENDING.
8. **Distributed systems need failure handling:** Kafka, retries, deduplication, and the outbox pattern will address problems beyond a simple CRUD API.
9. **Do not claim unimplemented features:** Be able to distinguish working functionality from architectural plans.
10. **Test failure scenarios:** A reliable payment system must be tested under retries, concurrency, service failures, and recovery conditions.

**Current achievement:** PayFlow has a working reactive payment creation API with PostgreSQL persistence and manually verified idempotency behaviour. The next major engineering milestone is implementing the Transactional Outbox Pattern.