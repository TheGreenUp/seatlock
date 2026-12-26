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

## Release a single-seat hold

`DELETE /api/v1/events/{eventId}/seats/{seatId}/holds/{holdId}` has no body.
The numeric IDs must be positive 64-bit integers. `holdId` must be a UUID in the
standard 36-character form; uppercase hexadecimal letters are accepted.

| Condition | HTTP status | Error code |
| --- | ---: | --- |
| Invalid, overflowing, zero or negative event ID | 400 | INVALID_EVENT_ID |
| Invalid, overflowing, zero or negative seat ID | 400 | INVALID_SEAT_ID |
| Invalid or abbreviated UUID | 400 | INVALID_HOLD_ID |
| Unknown event/seat or a seat belonging to another event | 404 | SEAT_NOT_FOUND |
| Stored hold differs from the requested hold, even if expired | 409 | HOLD_MISMATCH |
| Stored hold matches, or the matching seat has no stored hold | 204 | No response body |

Errors use the same `{status, code, message}` shape. A mismatch never returns the
stored identifier or changes its expiration. See [the release walkthrough](SL10_RELEASE.md).
