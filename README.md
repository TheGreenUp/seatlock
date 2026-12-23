# SeatLock

A learning project for event seat reservations, built with Java 21, Spring Boot, and PostgreSQL.

[![Backend CI](https://github.com/TheGreenUp/seatlock/actions/workflows/backend-ci.yml/badge.svg)](https://github.com/TheGreenUp/seatlock/actions/workflows/backend-ci.yml)

## What works today

Browse the event catalog and look up the seats assigned to an event. Seat reservations are in development.

| Endpoint | Returns |
| --- | --- |
| `GET /api/v1/ping` | API health check |
| `GET /api/v1/events` | Events ordered by start time |
| `GET /api/v1/events/{eventId}/seats` | Seats for an event, ordered by ID |

## Run locally

You'll need JDK 21 and PostgreSQL 17. Docker can run PostgreSQL locally and is required for the Testcontainers suite. The included Maven Wrapper handles Maven.

1. [Start PostgreSQL](backend/README.md#start-postgresql).
2. [Start the backend](backend/README.md#start-the-backend) on port 8080.
3. [Check the API](backend/README.md#check-the-ping-endpoint) or [run the tests](backend/README.md#run-tests).

## Project guide

- [Backend guide](backend/README.md) covers setup, example requests, and database migrations.
- [API errors](backend/API_ERRORS.md) documents the error response format.
