# API error semantics

`GET /api/v1/events/{eventId}/seats` uses the following error contract:

`eventId` is a positive integer identifying an event. A known event with no assigned seats returns `200 OK` with an empty JSON array.

| Condition | HTTP status | Error code | Public message |
| --- | ---: | --- | --- |
| `eventId` is non-numeric, zero, or negative | `400 Bad Request` | `INVALID_EVENT_ID` | `Event ID must be a positive number` |
| `eventId` is positive but no matching event exists | `404 Not Found` | `EVENT_NOT_FOUND` | `Event was not found` |

Both cases return the same JSON shape:

```json
{
  "status": 400,
  "code": "INVALID_EVENT_ID",
  "message": "Event ID must be a positive number"
}
```

Responses intentionally do not echo the supplied ID, exception details, database details, or stack traces.

For single-seat hold POST responses (400, 404, 409), see [the hold API contract](SEAT_HOLDS.md).
