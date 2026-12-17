# payment-system

A payment service built with Spring Boot and Domain-Driven Design. It creates payments **idempotently** and keeps them **consistent**, so a retried or concurrent request never produces a duplicate payment.

## Features

- `POST /payments` creates a payment, `GET /payments/{id}` reads one.
- Idempotent creation keyed on `(merchant, Idempotency-Key)`, safe under concurrent requests.
- `Payment` aggregate with an explicit lifecycle and optimistic locking.
- Errors returned as RFC 9457 problem details.
- Schema owned by Flyway migrations (Hibernate only validates it).

## Tech stack

Java 21 (virtual threads), Spring Boot 4.2, Spring Data JPA, Flyway, H2 in PostgreSQL mode, Gradle, JUnit 6.

## Getting started

```bash
./gradlew test       # run the tests
./gradlew bootRun    # start the service on http://localhost:8080
```

The default configuration uses an in-memory H2 database, so no setup is needed. Data is lost on restart.

## API

Both endpoints need the `X-Merchant-Id` header (a placeholder until authentication is added).

```bash
curl -i -X POST localhost:8080/payments \
  -H 'X-Merchant-Id: merchant-1' \
  -H 'Idempotency-Key: order-42' \
  -H 'Content-Type: application/json' \
  -d '{"amountMinor": 1250, "currency": "EUR"}'
```

`amountMinor` is in minor units (1250 = 12.50 EUR).

| Case | Response |
|---|---|
| New idempotency key | `201 Created` with a `Location` header |
| Same key, same payload | `200 OK` with `Idempotent-Replayed: true` |
| Same key, different payload | `422 Unprocessable Content` |
| Invalid body or missing header | `400 Bad Request` |
| Payment unknown, or owned by another merchant | `404 Not Found` |
| Illegal state transition | `409 Conflict` |

## How idempotency works

The payment and its `idempotency_key` record are written in **one transaction**, so either both exist or neither does. When two requests with the same key race, the database unique constraint picks the winner. The loser rolls back and replays the winner's result. A key is tied to a fingerprint of the request (amount and currency), so reusing it with different content is rejected.

## Payment lifecycle

```
CREATED -- authorize --> AUTHORIZED -- capture --> CAPTURED
   '                          '
   ' -- fail --> FAILED       ' -- void --> VOIDED
```

`CAPTURED`, `FAILED` and `VOIDED` are terminal. Only creation is exposed over HTTP so far; the other transitions exist in the domain model.

## Project structure

```
com.acme.payments
├── domain          Payment aggregate, Money, PaymentStatus, events, repository port
├── application     Use cases (create / get payment), commands, idempotency port
├── infrastructure  JPA repository, JDBC idempotency store, configuration
└── api.rest        Controller, request/response DTOs, exception handler
```

Dependencies point inwards: `api` and `infrastructure` depend on `application` and `domain`, never the reverse.

## Roadmap

- Authentication, replacing the `X-Merchant-Id` header.
- Endpoints for authorize, capture and void.
- Publishing domain events (outbox pattern).
- Refunds.
