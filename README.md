# Stockroom — Inventory & Order Service

[![CI](https://github.com/jodhsooch/inventory-order-service/actions/workflows/ci.yml/badge.svg)](https://github.com/jodhsooch/inventory-order-service/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 3.4](https://img.shields.io/badge/Spring%20Boot-3.4-brightgreen)
![License: MIT](https://img.shields.io/badge/License-MIT-blue)

A backend service for product inventory and order management, built to get the
hard parts of a checkout right: **never overselling stock under concurrency,
never double-charging a retried checkout, and never losing track of an order's
lifecycle.**

## Why it's interesting

- **Atomic stock reservation that cannot oversell.** Stock is reserved with a
  single conditional update (`... SET stock = stock - ? WHERE id = ? AND stock >= ?`)
  evaluated by the database, not a read-check-write in application code. Two
  customers racing for the last unit: exactly one succeeds. There's a test that
  fires 8 concurrent orders at 1 unit of stock and asserts precisely that.
- **All-or-nothing multi-line orders.** Every line is reserved in one transaction;
  if any line is short, the whole order is rejected and no stock moves. Lines are
  processed in product-id order so concurrent orders touch rows in a consistent
  order and don't deadlock each other.
- **Idempotent order placement.** An `Idempotency-Key` header (backed by a unique
  constraint) makes checkout retries safe — a replay returns the original order
  with `200 OK` instead of creating a duplicate or reserving stock twice.
- **An explicit order state machine.** `PENDING → CONFIRMED → SHIPPED → DELIVERED`,
  with cancellation allowed before shipping. Cancelling returns the reserved stock
  in the same transaction as the status change. Invalid transitions are `409`s,
  enforced in one place.
- **Price snapshots.** Order lines copy the product name, SKU and unit price at
  order time, so a catalogue price change never rewrites what a customer agreed
  to pay. Money is `BigDecimal` end to end.
- **Production-shaped API.** RFC 7807 problem responses, bean validation,
  pagination and search, OpenAPI docs, Actuator health/metrics with Prometheus
  output, optimistic locking on updates, and a non-root Docker image.

## Architecture

```mermaid
flowchart LR
    Client -->|REST /api/v1| API[Controllers<br/>validation, RFC 7807 errors]
    API --> PS[ProductService]
    API --> OS[OrderService<br/>transactions, idempotency]
    OS --> SM[Order state machine]
    PS --> DB[(PostgreSQL / H2)]
    OS -->|conditional stock updates| DB
```

| Layer | Responsibility |
| --- | --- |
| `api` | REST controllers, DTOs, validation, error handling |
| `service` | Transaction boundaries, stock reservation, order lifecycle |
| `domain` | JPA entities and the order state machine |
| `repository` | Spring Data JPA, including the atomic stock-update queries |

Design trade-offs (conditional updates vs. pessimistic/optimistic locking,
idempotency, scaling notes) are written up in
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Tech stack

Java 21 · Spring Boot 3.4 (Web, Data JPA, Validation, Actuator) · Maven ·
H2 for local runs, PostgreSQL via Docker Compose · springdoc-openapi ·
Micrometer/Prometheus · JUnit 5, AssertJ, MockMvc · GitHub Actions CI · Docker

## Quick start

Prerequisites: JDK 21 and Maven 3.9+ (or just Docker).

```bash
# Run locally (in-memory H2, seeded with a sample catalogue)
mvn spring-boot:run

# Or with Docker + PostgreSQL
docker compose up --build
```

Then open the interactive API docs at <http://localhost:8080/swagger-ui.html>.

### Place an order

```bash
# See the sample catalogue
curl http://localhost:8080/api/v1/products

# Order 2 keyboards (product id 1 in the sample data)
curl -X POST http://localhost:8080/api/v1/orders \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: checkout-123' \
  -d '{
        "customerEmail": "buyer@example.com",
        "items": [{ "productId": 1, "quantity": 2 }]
      }'
```

```json
{
  "id": "9d2f…",
  "customerEmail": "buyer@example.com",
  "status": "PENDING",
  "totalAmount": 159.98,
  "items": [
    {
      "productId": 1,
      "sku": "KB-100",
      "productName": "Mechanical Keyboard",
      "unitPrice": 79.99,
      "quantity": 2,
      "lineTotal": 159.98
    }
  ],
  "createdAt": "2026-12-22T10:00:00Z",
  "updatedAt": "2026-12-22T10:00:00Z"
}
```

Repeating the request with the same `Idempotency-Key` returns this same order
instead of placing a second one. Move it through its lifecycle with:

```bash
curl -X PATCH 'http://localhost:8080/api/v1/orders/<id>/status?status=CONFIRMED'
curl -X PATCH 'http://localhost:8080/api/v1/orders/<id>/status?status=SHIPPED'
curl -X PATCH 'http://localhost:8080/api/v1/orders/<id>/status?status=DELIVERED'
# or, before shipping:
curl -X PATCH 'http://localhost:8080/api/v1/orders/<id>/status?status=CANCELLED'
```

## API reference

| Method | Endpoint | Description |
| --- | --- | --- |
| `POST` | `/api/v1/products` | Create a product |
| `GET` | `/api/v1/products?q=keyboard&page=0&size=20` | List/search products |
| `GET` | `/api/v1/products/{id}` | Get one product |
| `PUT` | `/api/v1/products/{id}` | Update name, description, price |
| `POST` | `/api/v1/products/{id}/stock-adjustments` | Signed stock adjustment (never below zero) |
| `POST` | `/api/v1/orders` | Place an order; optional `Idempotency-Key` header |
| `GET` | `/api/v1/orders/{id}` | Get one order |
| `GET` | `/api/v1/orders?status=PENDING` | List orders, newest first |
| `PATCH` | `/api/v1/orders/{id}/status?status=CONFIRMED` | Transition an order |
| `GET` | `/actuator/health` · `/actuator/prometheus` | Health and metrics |
| `GET` | `/swagger-ui.html` | Interactive OpenAPI documentation |

Errors are RFC 7807 problem details, e.g. insufficient stock returns `409` with a
human-readable detail, and validation failures return `400` with per-field errors.

## Tests

```bash
mvn verify
```

The suite covers the state machine, stock reservation and rollback on partial
failure, price snapshots, idempotent replay, cancellation restocking, stock
adjustment guards — and a concurrency test proving 8 simultaneous orders for the
last unit produce exactly one success and zero oversell. CI runs the same build
plus a Docker image build on every push and pull request.

## Roadmap

- Payment integration with an outbox pattern for order events
- Stock reservation expiry for unpaid orders
- Authentication and role-based access (admin vs. customer)
- Flyway migrations and Testcontainers-based integration tests against PostgreSQL

## License

[MIT](LICENSE)
