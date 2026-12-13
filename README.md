# PayFlow

PayFlow is a distributed payment-processing demonstration built with Java 21 and Spring Boot 4.2.0. It separates HTTP/payment creation concerns into a reactive API service and asynchronous event processing into an independent worker service.

The API creates payments and transactional outbox events, Redis limits payment creation requests, Kafka transports payment events, and the worker validates and processes those events. PostgreSQL is the shared source of truth. Prometheus collects API metrics and Grafana provides a manually configured visualization layer.

> PayFlow is a learning and demonstration system, not a production payment gateway. It does not process real money or integrate with a real payment provider.

## Technical stack

| Area | Technology |
|---|---|
| Language/runtime | Java 21 |
| Framework | Spring Boot 4.2.0 |
| API programming model | Spring WebFlux |
| Worker programming model | Spring MVC |
| Database access | Spring Data R2DBC |
| Database | PostgreSQL 18 |
| Database migrations | Flyway, owned by the Payment API |
| Messaging | Apache Kafka 4.0 |
| Rate limiting | Redis 7 / Redis Lua script |
| Security | Spring Security, OAuth2 resource server, HS256 JWT |
| Metrics | Spring Boot Actuator, Micrometer, Prometheus registry |
| Monitoring | Prometheus and Grafana |
| Containerization | Docker and Docker Compose |
| Build tools | Maven and Maven Wrapper for the API; Maven for the worker |

## Architecture

```mermaid
flowchart LR
    Client[API Client]

    subgraph Docker[Docker Compose network]
        API[Payment API<br/>WebFlux :8080]
        Worker[Payment Worker<br/>Spring MVC :8081]
        PostgreSQL[(PostgreSQL 18<br/>:5432 internal)]
        Redis[(Redis 7<br/>:6379)]

        subgraph KafkaSystem[Kafka 4.0]
            PaymentTopic[[payment-events]]
            DLTTopic[[payment-events.DLT]]
        end

        Prometheus[Prometheus<br/>:9090]
        Grafana[Grafana<br/>:3000]
    end

    Client -->|HTTP| API
    API -->|R2DBC| PostgreSQL
    API -->|Redis Lua rate limiting| Redis
    API -->|Publish PAYMENT_CREATED| PaymentTopic

    PaymentTopic -->|Consume| Worker
    Worker -->|R2DBC| PostgreSQL
    Worker -->|Route exhausted or non-retryable events| DLTTopic

    Prometheus -->|Scrape every 15 seconds| API
    Grafana -->|PromQL queries| Prometheus
```

The Kafka service also exposes external port `9092` to the host and uses internal port `9094` for Docker network communication.

## Payment request flow

1. A client registers or logs in through the Payment API.
2. Login generates a 15-minute HS256 JWT containing:
   - `sub`: the user's UUID
   - `iss`: `payflow-api`
   - `roles`: `USER`
3. The client sends `POST /api/v1/payments` with:
   - `Authorization: Bearer <JWT>`
   - `Idempotency-Key: <client key>`
4. The payment rate-limit filter applies a Redis counter keyed by authenticated user subject.
5. `PaymentService` globally checks for an existing payment with the supplied idempotency key, without filtering by authenticated user.
6. When no payment exists, the API starts a reactive R2DBC transaction that atomically:
   - inserts the payment as `PENDING`
   - inserts the corresponding `PAYMENT_CREATED` outbox event
7. The scheduled outbox publisher claims pending events, publishes them to Kafka topic `payment-events`, and marks them as published.
8. The worker consumes `payment-events` and validates the event payload and fields.
9. The worker uses `processed_events.event_id` plus `ON CONFLICT DO NOTHING` to prevent duplicate processing.
10. For a valid, matching pending payment, the worker sets payment status to `SUCCESS` inside a reactive transaction.
11. Malformed or invalid events are handled as non-retryable by the Kafka error handler. Retryable runtime processing failures receive one initial attempt followed by up to three fixed two-second retries before routing to `payment-events.DLT`.

## Idempotency

Payment creation requires an `Idempotency-Key` request header.

The database has a globally unique partial index over `idempotency_key`:

```sql
UNIQUE (idempotency_key) WHERE idempotency_key IS NOT NULL
```

The lookup is global across all payments: `PaymentService` searches only by `Idempotency-Key`, without filtering by authenticated user ID. If the key already exists, the implementation compares the existing payment with the new request using:

- `orderId`
- `userId`
- `amount`
- `currency`

If all four values match, the API returns the existing payment. If any value differs, the API responds with `409 Conflict`. The payment status and timestamps are not part of this payload comparison.

## Transactional outbox

The API transaction creates the payment and its outbox event together. This avoids publishing an event that has no corresponding payment and avoids creating an orphan outbox record without a payment.

The outbox publisher:

- polls every five seconds
- claims up to ten events
- uses `FOR UPDATE SKIP LOCKED`
- retries Kafka failures with exponential delays from five seconds to five minutes
- marks exhausted or unreadable events as `FAILED`

Outbox statuses are:

- `PENDING`
- `PROCESSING`
- `PUBLISHED`
- `FAILED`

## Kafka duplicate processing

The worker inserts a record into `processed_events` in the same transaction used to validate and update the payment. Duplicate event IDs use `ON CONFLICT (event_id) DO NOTHING`.

This makes re-delivery safe when:

- the payment is already `SUCCESS`
- the event was already claimed and recorded
- Kafka redelivers the same event

The worker changes a payment to `SUCCESS` only when it is currently `PENDING` and every event/payment field matches.

## Worker Kafka error handling

The worker listener is configured with:

- topic: `payment-events`
- consumer group: `payment-worker-group`
- record acknowledgment mode
- fixed backoff: 2 seconds
- up to 3 retries after the initial attempt

Malformed or invalid payment events are not retried. Retryable runtime processing failures receive the initial attempt and up to three fixed two-second retries. After those attempts are exhausted, or for a non-retryable `IllegalArgumentException`, the record is sent to `payment-events.DLT` using the original Kafka partition.

## Redis rate limiting

The API applies rate limiting only to:

```text
POST /api/v1/payments
```

The Redis Lua script atomically increments a per-user key and sets a 60-second expiry on first use.

- Maximum allowed: 30 requests per 60-second window
- Key pattern: `rate-limit:payments:<subject>`
- Allowed requests add `X-RateLimit-Remaining`.
- Rejected requests return `429 Too Many Requests`, `Retry-After`, and `X-RateLimit-Remaining: 0`.
- Redis failures return `503 Service Unavailable` and do not continue to the payment controller.

## Observability

The API exposes only these configured Actuator endpoint groups:

```text
health
metrics
prometheus
```

Public unauthenticated endpoints:

- `/api/v1/health`
- `/actuator/health`
- `/actuator/health/**`
- `/actuator/prometheus`

`/actuator/metrics` remains JWT-protected.

The API publishes custom counters:

- `payment.rate_limit.allowed`
- `payment.rate_limit.rejected`
- `payment.rate_limit.redis_error`

Each counter has endpoint tag `/api/v1/payments`.

HTTP server request percentile histograms are enabled for `http.server.requests`.

Prometheus scrapes `payment-api:8080/actuator/prometheus` every 15 seconds. It does not scrape the worker.

Grafana is included for manual setup. No datasource or dashboard is provisioned automatically.

## Docker Compose services and ports

| Service | Host port | Container port | Purpose |
|---|---:|---:|---|
| Kafka | `9092` | `9092` external listener | External Kafka access |
| Kafka internal listener | — | `9094` | Docker-network client access |
| Kafka controller listener | — | `9093` | Kafka controller quorum |
| Redis | `6379` | `6379` | Rate limiting and Redis connectivity |
| PostgreSQL | `5434` | `5432` | Shared PayFlow database |
| Payment API | `8081` | `8080` | HTTP API |
| Payment Worker | `8082` | `8081` | Actuator/worker runtime |
| Prometheus | `9090` | `9090` | Metrics scraping |
| Grafana | `3001` | `3000` | Metrics visualization |

Named volumes:

- `kafka-data`
- `redis-data`
- `postgres-data`
- `grafana-data`

## Prerequisites

- Docker Desktop with Docker Compose
- Java 21 for host-based tests
- Maven for host-based worker tests
- PostgreSQL 18 client tools for the backup script
- Windows PowerShell 5.1 or PowerShell 7

The API Docker build uses Maven and Java 21 in the builder stage. The worker Docker build uses Maven in the builder stage. Both runtime stages use Eclipse Temurin Java 21 JRE and run as a non-root `spring` user.

## Environment setup

Create a root `.env` file containing names only from this project:

```dotenv
POSTGRES_USER=postgres
POSTGRES_PASSWORD=<choose-a-local-password>
JWT_SECRET=<choose-a-secret-of-at-least-32-bytes>
```

The values are intentionally left as placeholders. Do not commit real credentials or secrets.

Compose behavior:

- `POSTGRES_USER` defaults to `postgres` if omitted.
- `POSTGRES_PASSWORD` is required.
- `JWT_SECRET` is required and must produce at least 32 UTF-8 bytes.
- PostgreSQL database name is fixed as `payflow_db`.

## Start the stack

From the project root:

```powershell
docker compose up --build -d
```

Compose startup dependencies are:

- Payment API waits for healthy Kafka, Redis and PostgreSQL.
- Payment Worker waits for healthy Kafka and PostgreSQL and for the Payment API to become healthy.

No root README or application startup procedure should be interpreted as a production deployment process.

## Service verification

Check Compose services:

```powershell
docker compose ps
```

Payment API health:

```powershell
Invoke-RestMethod http://localhost:8081/api/v1/health
```

Payment API Actuator health:

```powershell
Invoke-RestMethod http://localhost:8081/actuator/health
```

Prometheus metrics:

```powershell
Invoke-WebRequest http://localhost:8081/actuator/prometheus
```

Prometheus UI:

```text
http://localhost:9090
```

Grafana UI:

```text
http://localhost:3001
```

PostgreSQL host endpoint:

```text
localhost:5434
```

Redis host endpoint:

```text
localhost:6379
```

Kafka external endpoint:

```text
localhost:9092
```

## API endpoints

### `GET /api/v1/health`

Authentication: none.

Example response (the implemented response contains exactly these fields):

```json
{
  "status": "UP",
  "service": "payment-api",
  "timestamp": "2026-12-13T00:00:00Z"
}
```

### `POST /api/v1/auth/register`

Authentication: none.

Request:

```json
{
  "email": "user@example.com",
  "password": "replace-with-a-local-password"
}
```

Validation:

- Email must be valid and no longer than 255 characters.
- Password is required and must contain 8–72 characters.

Response: `201 Created`

```json
{
  "id": "00000000-0000-0000-0000-000000000000",
  "email": "user@example.com",
  "createdAt": "2026-12-13T00:00:00Z"
}
```

Duplicate email: `409 Conflict`.

### `POST /api/v1/auth/login`

Authentication: none.

Request:

```json
{
  "email": "user@example.com",
  "password": "replace-with-a-local-password"
}
```

Response: `200 OK`

```json
{
  "accessToken": "<jwt-issued-by-the-api>",
  "tokenType": "Bearer",
  "expiresIn": 900
}
```

Invalid credentials: `401 Unauthorized`.

### `POST /api/v1/payments`

Authentication: Bearer JWT.

Required headers:

```text
Authorization: Bearer <jwt-issued-by-login>
Idempotency-Key: <unique-client-key>
Content-Type: application/json
```

Request:

```json
{
  "orderId": "ORD-001",
  "amount": 100.00,
  "currency": "INR"
}
```

Validation:

- `orderId` is required and has a maximum of 100 characters.
- `amount` is required and must be at least `0.01`.
- `currency` is required and must match an uppercase three-letter pattern.

Response: `201 Created`

```json
{
  "id": "00000000-0000-0000-0000-000000000000",
  "orderId": "ORD-001",
  "userId": "00000000-0000-0000-0000-000000000000",
  "amount": 100.00,
  "currency": "INR",
  "status": "PENDING",
  "createdAt": "2026-12-13T00:00:00Z"
}
```

Possible responses:

- `401 Unauthorized`: missing or invalid JWT
- `429 Too Many Requests`: rate limit exceeded
- `503 Service Unavailable`: Redis rate-limit check failed
- `409 Conflict`: idempotency key was reused for a different payment request

### Actuator endpoints

| Endpoint | Authentication |
|---|---|
| `/actuator/health` | Public |
| `/actuator/health/**` | Public |
| `/actuator/prometheus` | Public |
| `/actuator/metrics` | JWT required |

The API health Docker check calls `/api/v1/health` inside the container.

## Database migrations

PostgreSQL database ownership belongs to the **Payment API**. The worker does not execute Flyway and has no Flyway dependency.

Five migrations are located in `payment-api/src/main/resources/db/migration/`:

1. `V1__create_users.sql`
2. `V2__add_version_to_users.sql`
3. `V3__create_payments.sql`
4. `V4__create_outbox_events.sql`
5. `V5__create_processed_events.sql`

The migrations cover:

- `users`
- `payments`
- `outbox_events`
- `processed_events`

The migrations use PostgreSQL-compatible idempotent table, constraint and index creation. They do not truncate, drop or modify existing application rows. Existing snapshot-compatible objects are retained.

## Running tests

### Payment API

From `payment-api/`:

```powershell
.\mvnw.cmd test
```

or:

```powershell
mvn test
```

API tests include:

- JWT generation and validation
- Security and public/protected endpoint behavior
- Registration and login
- Payment transaction rollback
- Concurrent idempotency
- Redis unit and integration behavior
- Rate-limit filter counters and headers
- Outbox publisher behavior
- Redis connectivity
- Application context loading

Some Spring integration tests require PostgreSQL and/or Redis according to their test configuration.

### Payment Worker

From `payment-worker/`:

```powershell
mvn test
```

Worker tests include:

- Application context loading
- Successful pending-payment processing
- Duplicate event protection
- Transaction rollback on mismatched event fields

## PostgreSQL backup

The repository provides:

```text
scripts/backup-postgres.ps1
```

The script:

- reads `POSTGRES_USER` and `POSTGRES_PASSWORD` from the root `.env`
- connects to `localhost:5434`
- backs up database `payflow_db`
- uses `C:\Program Files\PostgreSQL\18\bin\pg_dump.exe`
- writes custom-format dumps with blobs
- creates the `backups` directory when needed
- prints the backup path and byte size

Run it from PowerShell:

```powershell
.\scripts\backup-postgres.ps1
```

Each backup uses:

```text
backups/payflow_yyyyMMdd_HHmmss.dump
```

No restore script is currently included.

## Repository structure

```text
.
├── compose.yaml
├── prometheus/
│   └── prometheus.yml
├── scripts/
│   └── backup-postgres.ps1
├── payment-api/
│   ├── Dockerfile
│   ├── .dockerignore
│   ├── pom.xml
│   ├── mvnw
│   ├── mvnw.cmd
│   └── src/
│       ├── main/java/
│       ├── main/resources/
│       └── test/java/
└── payment-worker/
    ├── Dockerfile
    ├── .dockerignore
    ├── pom.xml
    ├── README.md
    └── src/
        ├── main/java/
        ├── main/resources/
        └── test/java/
```

## Current limitations

- There is no real payment-provider integration; processing is simulated by setting valid pending payments to `SUCCESS`.
- The API and worker are not covered by end-to-end Docker Compose tests in this repository.
- Grafana has no checked-in datasource or dashboard provisioning.
- Prometheus scrapes the Payment API only.
- No worker-specific metrics endpoint or scrape job is configured.
- No restore script or automated restore procedure is included.
- No central logging or alerting configuration is included.
- Flyway is owned by the API; the worker does not run migrations.
- Existing database or migration checksum differences must be handled before repeatable API startup on that database.

## Future improvements

The following are not implemented and should not be considered current features:

- Kubernetes deployment and manifests
- AWS deployment
- ELK or other centralized log shipping
- Grafana datasource and dashboard provisioning
- Worker Prometheus metrics
- Real payment-provider integration
- Automated database restore tooling
- TLS, secret management and external identity-provider integration
- Horizontal scaling and formal load testing

## Compose validation

From the project root:

```powershell
docker compose config --quiet
```

This command validates the Compose file without starting or recreating containers.
