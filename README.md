# payment-system

A payment service built with Spring Boot and Domain-Driven Design. It creates payments **idempotently** and keeps them **consistent**, so a retried or concurrent request never produces a duplicate payment.

## Features

- `POST /payments` creates a payment, `GET /payments/{id}` reads one.
- `POST /payments/{id}/authorize` and `POST /payments/{id}/capture` drive the payment through the PSP.
- Idempotent creation keyed on `(merchant, Idempotency-Key)`, safe under concurrent requests.
- Safe handling of PSP calls that never answer (`PENDING_CONFIRMATION`), with idempotent retries.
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

All endpoints need the `X-Merchant-Id` header (a placeholder until authentication is added).

```bash
curl -i -X POST localhost:8080/payments \
  -H 'X-Merchant-Id: merchant-1' \
  -H 'Idempotency-Key: order-42' \
  -H 'Content-Type: application/json' \
  -d '{"amountMinor": 1250, "currency": "EUR"}'
```

`amountMinor` is in minor units (1250 = 12.50 EUR).

| Endpoint | Case | Response |
|---|---|---|
| `POST /payments` | New idempotency key | `201 Created` with a `Location` header |
| | Same key, same payload | `200 OK` with `Idempotent-Replayed: true` |
| | Same key, different payload | `422 Unprocessable Content` |
| `POST /payments/{id}/authorize` | Approved / declined by the PSP | `200 OK` (`AUTHORIZED` / `FAILED`) |
| | PSP gave no answer | `202 Accepted` (`PENDING_CONFIRMATION`); call again to re-check |
| | Already authorized | `200 OK`, unchanged |
| `POST /payments/{id}/capture` | Captured | `200 OK` (`CAPTURED`) |
| | PSP rejected the capture | `422`, payment stays `AUTHORIZED` |
| | PSP gave no answer | `504 Gateway Timeout`, safe to retry |
| any | Invalid body or missing header | `400 Bad Request` |
| | Payment unknown, or owned by another merchant | `404 Not Found` |
| | Illegal state transition | `409 Conflict` |

Responses include `status`, `pspReference` and `failureReason`.

## How idempotency works

The payment and its `idempotency_key` record are written in **one transaction**, so either both exist or neither does. When two requests with the same key race, the database unique constraint picks the winner. The loser rolls back and replays the winner's result. A key is tied to a fingerprint of the request (amount and currency), so reusing it with different content is rejected.

## PSP integration

Authorize and capture call the payment service provider through the `PaymentGateway` port, **outside** any database transaction, so a slow PSP never holds a connection or lock. The result is then recorded in a short transaction with an optimistic-lock retry. Every PSP call carries an idempotency key derived from the payment id, so repeating it after an unknown outcome never charges twice.

If the PSP does not answer, the payment moves to `PENDING_CONFIRMATION` rather than `FAILED`, because it may have been approved. Calling authorize again asks the PSP again.

Only a fake PSP exists so far. `FakePaymentGateway` is in-memory and idempotent per key, and the amount (in minor units) selects a scenario:

| Amount | Scenario |
|---|---|
| 666 | Authorization declined |
| 408 | Authorization processed, first response lost |
| 403 | Capture rejected |
| 504 | Capture processed, first response lost |
| anything else | Success |

## Payment lifecycle

| From | Action | To |
|---|---|---|
| `CREATED` | authorize | `AUTHORIZED` |
| `CREATED` | fail | `FAILED` |
| `CREATED` | PSP outcome unknown | `PENDING_CONFIRMATION` |
| `PENDING_CONFIRMATION` | authorize | `AUTHORIZED` |
| `PENDING_CONFIRMATION` | fail | `FAILED` |
| `AUTHORIZED` | capture | `CAPTURED` |
| `AUTHORIZED` | void | `VOIDED` |

`CAPTURED`, `FAILED` and `VOIDED` are terminal. Void exists in the domain model but is not exposed over HTTP yet.

## Project structure

```
com.acme.payments
├── domain          Payment aggregate, Money, PaymentStatus, events, repository port
├── application     Use cases (create / get / authorize / capture), commands, ports (idempotency, PSP gateway)
├── infrastructure  JPA repository, JDBC idempotency store, fake PSP gateway, configuration
└── api.rest        Controller, request/response DTOs, exception handler
```

Dependencies point inwards: `api` and `infrastructure` depend on `application` and `domain`, never the reverse.

## Roadmap

- Authentication, replacing the `X-Merchant-Id` header.
- A real PSP adapter for `PaymentGateway`.
- Void endpoint.
- Background reconciliation of `PENDING_CONFIRMATION` payments.
- Publishing domain events (outbox pattern).
- Refunds.
