# Backend guide

## Requirements

- JDK 21. Check the active JDK with `java -version`.
- Spring Boot 4.2.0, configured in the backend POM.
- Maven 3.10.1, downloaded by the included Maven Wrapper on first use. A separate Maven installation is not required.
- PostgreSQL 17 for local development. The example below runs it with Docker.
- A running Docker engine for the test suite. Testcontainers starts its own PostgreSQL instance.

## Run locally

### Start PostgreSQL

If you already have PostgreSQL, create a local database and use its connection settings in the next step. Otherwise, create a development container once using the [official PostgreSQL image](https://hub.docker.com/_/postgres):

```sh
docker run --name seatlock-postgres -d -p 127.0.0.1:5433:5432 -e POSTGRES_DB=seatlock -e POSTGRES_USER=seatlock -e POSTGRES_PASSWORD=seatlock-dev-only -v seatlock-postgres-data:/var/lib/postgresql/data postgres:17
docker exec seatlock-postgres pg_isready -h 127.0.0.1 -U seatlock -d seatlock
```

Wait until PostgreSQL accepts connections. To start this container again after stopping it, run `docker start seatlock-postgres`. The named volume preserves the database between starts. The password above is for local development only. Keep real credentials out of Git.

### Start the backend

Run the commands for your shell from the repository root. If you use your own PostgreSQL instance, substitute its URL, username, and password.

**Windows (PowerShell)**

```powershell
$env:DB_URL = 'jdbc:postgresql://127.0.0.1:5433/seatlock'
$env:DB_USERNAME = 'seatlock'
$env:DB_PASSWORD = 'seatlock-dev-only'
cd backend
.\mvnw.cmd spring-boot:run
```

**macOS / Linux**

```sh
export DB_URL='jdbc:postgresql://127.0.0.1:5433/seatlock'
export DB_USERNAME='seatlock'
export DB_PASSWORD='seatlock-dev-only'
cd backend
./mvnw spring-boot:run
```

### Check the ping endpoint

Once the application has started, send a request from a second terminal:

```sh
curl -i http://localhost:8080/api/v1/ping
```

In Windows PowerShell, use `curl.exe` in place of `curl`.

Expected response: HTTP `200 OK`, `Content-Type: application/json`, and this JSON body:

```json
{"message":"pong"}
```

### List events

`GET /api/v1/events` returns HTTP `200 OK` with a JSON array:

```sh
curl -i http://localhost:8080/api/v1/events
```

In Windows PowerShell, use `curl.exe`. An empty catalog returns `[]`. When events exist, each item contains a numeric `id`, a `name`, and a `startsAt` timestamp in ISO 8601 UTC:

```json
[
  {"id": 30, "name": "Jazz Evening", "startsAt": "2026-12-12T18:00:00Z"},
  {"id": 40, "name": "Board Game Night", "startsAt": "2026-12-12T18:00:00Z"},
  {"id": 10, "name": "Film Screening", "startsAt": "2026-12-13T18:00:00Z"}
]
```

Events are sorted by `startsAt` ascending, then by `id` ascending when two events start at the same instant. Spring Data JPA applies this order when reading PostgreSQL. The controller returns an `EventDto` for each row so the HTTP contract stays separate from the persistence model.

The example shows an existing catalog. Migrations create empty tables. Press `Ctrl+C` in the application terminal to stop the backend.

### List seats for an event

`GET /api/v1/events/{eventId}/seats` returns the seats assigned to one event:

```sh
curl -i http://localhost:8080/api/v1/events/30/seats
```

A successful response uses HTTP `200 OK`. Each item contains the seat `id`, `label` and effective `status` (`AVAILABLE` or `HELD`). Seats are ordered by `id` ascending:

```json
[
  {"id": 101, "label": "A1", "status": "AVAILABLE"},
  {"id": 102, "label": "A2", "status": "AVAILABLE"}
]
```

An existing event without assigned seats returns `200 OK` with `[]`. A non-numeric, zero, or negative `eventId` returns `400 Bad Request`; an unknown positive `eventId` returns `404 Not Found`. Both failures use the consistent non-sensitive response documented in [API error semantics](API_ERRORS.md).

### Temporarily hold one seat

```sh
curl -i -X POST http://localhost:8080/api/v1/events/30/seats/101/holds
```

A successful request returns HTTP `201 Created` with a server-generated `holdId` and a UTC `expiresAt`, using a fixed five-minute TTL. An active hold returns `409 Conflict`; unknown or cross-event seats return `404 Not Found`; invalid IDs return `400 Bad Request`. Expired holds appear as `AVAILABLE` in inventory and can be acquired again. The inventory never exposes hold IDs.

See [seat hold design and contract](SEAT_HOLDS.md) for transaction boundaries, database time, expiration semantics, concurrency tests and limitations.

### Verify Flyway migrations

On startup, Flyway applies pending migrations. An empty database gets V1 (`events`), V2 (`seats`), and V3 (hold fields and invariants). A database already at V1 receives V2 and V3; one already at V2 receives only V3. Existing events and seats are preserved. On the next startup against the same database, Flyway reports that the schema is up to date.

For the Docker example above, inspect the migration history with:

```sh
docker exec seatlock-postgres psql -U seatlock -d seatlock -c "SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;"
```

Expect one successful entry each for versions `1`, `2` and `3`. Restarting the backend leaves the entries unchanged.

## Database schema

- [V1 — Events](src/main/resources/db/migration/V1__create_events.sql) creates `events` with a generated numeric ID, a required nonblank name, and a required start time.
- [V2 — Seats](src/main/resources/db/migration/V2__create_seats.sql) creates `seats` with a generated numeric ID, a required `event_id` referencing `events.id`, and a required nonblank `label` such as `A1`.

- [V3 — Seat holds](src/main/resources/db/migration/V3__add_seat_holds.sql) adds nullable hold IDs and expiration timestamps with consistency and uniqueness constraints.

A label is unique within its event. For example, two different events can each have an `A1`, while a second `A1` in the same event is rejected. Label comparison is case-sensitive, so `A1` and `a1` are distinct. PostgreSQL also rejects deleting an event that still has seats. Seat inventory is currently managed at the database level.

## Run tests

With Docker running, run the Maven verification build from the `backend` directory:

```powershell
.\mvnw.cmd clean verify
```

On macOS / Linux, run `./mvnw clean verify`.

Testcontainers starts disposable PostgreSQL 17 instances for the database-backed tests. These tests use their own connection settings.

- `BackendApplicationTests` checks that the Spring application context starts with PostgreSQL and its Flyway schema.
- `EventControllerIntegrationTest` sends requests through MockMvc against real PostgreSQL. It checks the event catalog, seat lookup for a known event, and the documented `400` and `404` seat error responses.
- `SeatSchemaIntegrationTest` verifies a fresh install and an upgrade from V1 with existing data. It also checks generated seat IDs, event references, nonblank labels, per-event uniqueness and case sensitivity, and the restriction on deleting events with seats.
- `SeatHoldControllerTest` checks the HTTP hold contract and errors.
- `SeatHoldIntegrationTest` checks acquisition, expiration and concurrent contenders on PostgreSQL.
- `SeatHoldSchemaIntegrationTest` checks the migration and stored invariants.
- `PingControllerTest` checks HTTP `200` and the JSON `message` field through MockMvc.

GitHub Actions runs the same Maven verification on Linux with JDK 21 when a pull request targeting `main` is opened or updated.
