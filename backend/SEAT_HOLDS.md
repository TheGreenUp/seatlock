# SL-9: atomic single-seat holds

## HTTP contract

`POST /api/v1/events/{eventId}/seats/{seatId}/holds` has no request payload or client-controlled time/TTL. It returns `201 Created`:

```json
{"holdId":"c612b999-ae12-4ca9-b6b0-7ee3e1eff022","expiresAt":"2026-12-23T12:05:00Z"}
```

The server generates a UUID and PostgreSQL supplies an expiration exactly five minutes after the acquisition time. The public inventory `GET /api/v1/events/{eventId}/seats` now returns `id`, `label`, `status`, ordered by seat ID. It never includes a hold identifier or expiration:

```json
[{"id":101,"label":"A1","status":"HELD"},{"id":102,"label":"A2","status":"AVAILABLE"}]
```

| Condition on POST | Status | Error code |
| --- | --- | --- |
| Invalid, overflowing, zero or negative event ID | 400 | INVALID_EVENT_ID |
| Invalid, overflowing, zero or negative seat ID | 400 | INVALID_SEAT_ID |
| Unknown event/seat or a seat belonging to another event | 404 | SEAT_NOT_FOUND |
| Matching seat has an unexpired hold | 409 | SEAT_HELD |

Errors retain the existing `{status, code, message}` JSON shape without SQL or stack traces. A conflict does not replace the identifier or extend the TTL. Query parameters and request fields cannot configure the fixed TTL.

## Stored invariants and effective state

V3 adds nullable `hold_id UUID` and `hold_expires_at TIMESTAMPTZ`. A check constraint accepts either two nulls or two non-null values with a finite expiration. A unique constraint prevents the same identifier being stored for two seats. V1 and V2 remain unchanged; adding nullable fields leaves existing seats available and preserves their IDs, labels and event relationships.

A separate status column would duplicate information and permit contradictory states. The status is instead derived:

- no hold: AVAILABLE;
- `hold_expires_at > database time`: HELD;
- `hold_expires_at <= database time`: AVAILABLE, even if expired fields remain stored.

Expired fields may stay in PostgreSQL until the next successful acquisition replaces them. No cleanup scheduler is needed for correctness. Expiration itself is a logical time transition, not a mandatory write. PostgreSQL `statement_timestamp()` gives all inventory rows one consistent reference instant at the beginning of that query. As with any read response, this is a snapshot, not a promise that a subsequent POST will succeed.

## Acquisition and transaction boundary

`SeatHoldService.hold` is a public Spring-managed `@Transactional(isolation = READ_COMMITTED)` operation. Both JDBC statements use the same transaction-bound datasource connection; Spring's JPA transaction manager also exposes that connection to JdbcTemplate.

1. Validate both path IDs before accessing the database.
2. Select the matching `(event_id, id)` row `FOR UPDATE`. A mismatched event cannot acquire or mutate another event's seat. No matching row produces 404.
3. Once the lock has been acquired, issue a conditional UPDATE. Its materialized CTE samples `clock_timestamp()` once, compares expiration to that instant, and sets a new expiration to that same instant plus five minutes.
4. A returned row supplies the generated hold ID and persisted expiration; no returned row means a still-active hold and results in 409.
5. The transaction commits before the controller receives the DTO and Spring writes the 201 response. Exceptions roll back the transaction and release the lock.

The second contender waits on the same row. At READ COMMITTED, after the first commit it observes the updated version and the conditional UPDATE cannot replace an active winner. Independent rows remain independently lockable; there is no JVM-wide or event-wide mutex. The database lock protects this invariant across multiple application instances.

The lock SELECT is intentionally separate from the time-sampling UPDATE: PostgreSQL `now()` represents transaction start, and even a statement timestamp can precede a lock wait. Sampling once *after* obtaining the row lock handles expiration during that wait and gives the new hold its full TTL. The SQL condition is still the authoritative availability check; a preliminary unlocked read is never used to grant a hold.

An atomic conditional UPDATE without an explicit initial lock is also possible, but requires careful analysis of where the clock is sampled while waiting and PostgreSQL re-evaluates rows. This increment chooses the explicit lock sequence for clear time and transaction semantics. Lock waits are database-managed; no automatic retry or NOWAIT/SKIP LOCKED behavior is introduced.

## Implementation map

| File | Responsibility |
| --- | --- |
| V3__add_seat_holds.sql | Add fields and stored invariants without editing applied migrations |
| SeatHoldRepository | Ordered public projection, row lock, conditional UPDATE RETURNING, database clock |
| SeatHoldService | ID validation, transaction, UUID generation, 404/409 outcomes |
| SeatHoldController | POST route and 201 JSON response |
| SeatHoldDto / SeatStatus / SeatDto | Explicit HTTP contracts, separate from JPA entities |
| EventService / EventController | Route inventory reads through the database-time projection |
| GlobalControllerAdvice | Map domain failures and malformed IDs into the existing API error contract |

JDBC is deliberately used for the PostgreSQL-specific locking/time/RETURNING operations. The existing JPA event catalog remains intact. No additional library or infrastructure is required.

## Verification design

- SeatHoldControllerTest exercises real Spring MVC routing, ID conversion, response serialization and advice with a small repository stub. It does not claim to prove SQL or concurrency.
- SeatHoldSchemaIntegrationTest runs fresh V1-V3 and V2-to-V3 upgrades on PostgreSQL, preserves existing data, and checks invalid field pairs/identifier uniqueness. Invalid writes run separately in autocommit, preventing one expected error from aborting later assertions.
- SeatHoldIntegrationTest has no enclosing test transaction: fixtures are committed, and each HTTP request enters its own service transaction. Four worker threads synchronize at a barrier. Exactly one response must be 201, all others 409, and the database must contain the winning response ID. Both available and expired rows are tested.
- Expiry fixtures use database SQL instead of sleeping for five minutes. A separate raw JDBC transaction deliberately blocks one seat; the test observes PostgreSQL's actual lock wait, verifies that another seat remains acquirable, releases the first lock after expiry and checks the new TTL relative to release time.
- Existing inventory strict-JSON assertions gain the new status field. The existing fresh schema assertion now expects migrations 1, 2 and 3. Other existing cases remain in the full Maven run.

Run from backend with Docker available: `mvnw.cmd clean verify` on Windows, `./mvnw clean verify` on Unix. Read the execution evidence separately; the presence of a test is not a PASS.

## Limits

This increment has no authentication, ownership, idempotency, confirmation, cancellation, multi-seat holds or payment. A hold ID is a reference, not an authentication credential. Client retries after a lost successful response may receive 409 because there is no idempotency contract yet. Inventory does not leak another client's hold ID. Public production readiness is outside this increment.

## Execution evidence (2026-12-23)

Base commit: `630faa99afcaed8f0fe00ae5f5db4f445664d1dc`, from the human's `feature/SL-9-add-seats-hold` checkout. Work was implemented in an isolated copy because the original checkout is not a writable sandbox root. The original staged empty V3 and modified frontend README were preserved.

1. `mvn -B clean verify`: application and all seven test source files compiled. Docker-backed initialization failed. The existing ping test then stalled on Mockito/ByteBuddy self-attachment (`could not open (5) pipe ... javatool`); this first run was interrupted.
2. `mvn -B -Dtest=SeatHoldControllerTest -DforkCount=0 test`: BUILD SUCCESS, 7 tests, 0 failures, 0 errors, 0 skipped.
3. `mvn -B clean verify -DargLine=-javaagent:<local mockito-core-5.24.0.jar> -Dsurefire.exitTimeout=10`: completed Maven test reporting with BUILD FAILURE. Preloading the existing Mockito agent fixed the self-attach issue without changing the project's build configuration. Surefire reported 13 entries: 8 passed, 5 initialization errors, 0 assertion failures, 0 skipped. The 8 passing tests are the new HTTP contract tests (7) and the existing ping test (1). The five errors are the PostgreSQL-backed suites, including the new schema and hold suites; each initializationError is NOT an executed acceptance test.

Docker CLI and Testcontainers both report denied access to the Docker named pipe. Real migration, SQL, expiration and concurrency behavior remain BLOCKED in this runtime. They must be executed in an environment with accessible Docker before acceptance. No green CI, formal review, commit, push, merge or Jira transition is claimed.

`git diff --check` passed. The final patch targets feature/SL-9-add-seats-hold at commit 630faa99afcaed8f0fe00ae5f5db4f445664d1dc and creates V3 as a new file. During implementation the human temporarily switched to main and then returned to SL-9; no branch switches or original files were changed by this implementation. The initially staged empty V3 is no longer present in the final target checkout. Its scope is README plus backend implementation, tests and documentation; no frontend or CI files are included.
