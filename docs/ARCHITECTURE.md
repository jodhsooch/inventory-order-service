# Architecture and design decisions

## Problem

A small shop's inventory and orders look like simple CRUD — until two customers
buy the last item at the same moment, a checkout request times out and is retried,
or someone cancels an order that already shipped. This service is built around
those failure modes rather than the happy path.

## Key decisions

### Conditional updates for stock, not read-check-write

The naive implementation reads the product, checks `stock >= quantity` in Java,
then writes the new stock. Under concurrency both racers read stock = 1, both
pass the check, and the shop oversells.

Instead, reservation is a single statement whose guard the database evaluates
atomically:

```sql
UPDATE products
SET stock_quantity = stock_quantity - :quantity, version = version + 1
WHERE id = :id AND stock_quantity >= :quantity
```

One racer updates one row; the other updates zero rows and gets a `409`. No
application-level locking, no retry loop, and it works identically across
multiple service instances because the database is the arbiter.

Alternatives considered:

- **Pessimistic locking** (`SELECT ... FOR UPDATE`) also works, but holds row
  locks for the whole transaction and serialises unrelated work on hot products.
- **Optimistic locking alone** (`@Version` + retry) turns contention into
  failures that callers must retry, and the retry can still oversell if written
  carelessly. `@Version` is still used here for catalogue/order updates, where
  conflicts are rare and a `409` is the right answer.

### One transaction per order, lines in a consistent order

All lines of an order are reserved inside a single transaction: if any line is
short, everything rolls back, so stock is never taken for an order that doesn't
exist. Duplicate lines for the same product are merged first, and lines are
processed in ascending product-id order. Consistent lock ordering is what stops
two multi-line orders from deadlocking each other by grabbing rows in opposite
orders.

### Idempotency keys for checkout

Networks fail after the server commits but before the client sees the response;
the client retries and would otherwise order twice. `POST /api/v1/orders` accepts
an `Idempotency-Key`, stored with a unique constraint. A replay returns the
original order (`200 OK`) without reserving stock again. The unique constraint is
the backstop for two identical requests arriving simultaneously.

### Explicit state machine for orders

Order status is not a free-form string that any code path can set. Transitions
are defined on the `OrderStatus` enum — `PENDING → CONFIRMED → SHIPPED →
DELIVERED`, cancellation only from `PENDING`/`CONFIRMED` — and enforced in the
domain object. Cancelling releases the reserved stock in the same transaction as
the status change, so inventory and order state can never disagree.

### Price snapshots and BigDecimal money

Order lines snapshot SKU, name and unit price. Catalogue edits afterwards do not
rewrite history. All money is `BigDecimal` with scale 2, validated at the API
boundary; totals are computed server-side, never trusted from the client.

### Errors as RFC 7807 problem details

Every error — validation, not found, conflict, concurrent update — returns the
same problem-detail shape with a stable title and a human-readable detail, so
clients can branch on status codes and show the detail to users.

## Data model

- `products` — unique SKU, name, description, price, stock quantity, optimistic
  locking version, timestamps.
- `orders` — UUID id, optional unique idempotency key, customer email, status,
  total, version, timestamps.
- `order_items` — product id plus snapshotted SKU/name/unit price and quantity.

H2 gives zero-setup local runs; Docker Compose runs the same image against
PostgreSQL. Schema is managed by Hibernate `ddl-auto: update` for this project;
a production deployment would use versioned migrations (Flyway).

## Scaling notes

- The service is stateless; correctness under concurrency comes from the
  database, so it scales horizontally without coordination.
- Hot products concentrate row contention on the conditional update. That is
  inherent to accurate stock; the usual next steps are reservation queues or
  partitioning stock by warehouse, both of which trade exactness for throughput.
- Order events (placed, shipped, cancelled) would be published via a
  transactional outbox to avoid dual-write inconsistencies with a broker.
- Unpaid `PENDING` orders holding stock would get a reservation expiry job that
  cancels and restocks after a TTL.

## Known limitations

- No authentication yet; admin operations (catalogue, stock adjustments, status
  transitions) would sit behind role-based access in production.
- Payments are out of scope; `CONFIRMED` represents an accepted/paid order.
- A single stock count per product — no multi-warehouse locations.
