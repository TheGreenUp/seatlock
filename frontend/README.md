# SeatLock frontend — event catalog and seat inventory

React + TypeScript + Vite event catalog and read-only seat inventory. The application uses the real API; mock responses exist only in tests.

## Requirements and local setup

Node.js 22.12+ within major 22 and npm 10–12. Run from `frontend/`:

```powershell
npm ci
npm run dev
```

Open http://127.0.0.1:5173. Start the backend separately following the root README.
Vite proxies relative `/api` requests to `http://127.0.0.1:8080`, preserving the path.
For another local backend address, copy `.env.example` to `.env.local`, change `BACKEND_TARGET`, and restart Vite.
No backend CORS changes are required. Do not put credentials in the target URL.

```powershell
npm run typecheck
npm test
npm run build
npm run preview
```

`preview` serves built assets; it does not provide the development API proxy. Production routing and deployment are outside SL-7.

## Contract and design

- [SL-7](https://seatlock.atlassian.net/browse/SL-7) uses the SL-5 event catalog contract: `GET /api/v1/events` returns an array of `{ id: number, name: string, startsAt: string }`, or `[]`.
- `src/api/events.ts` handles transport and response validation. Non-2xx, network, JSON and invalid-contract responses produce a recoverable error; undocumented error bodies are not interpreted.
- `src/App.tsx` renders loading, empty, populated and error states. Retry makes a new request. Cleanup aborts requests, and abandoned requests cannot update state.
- Response order is preserved. Event names are React text nodes. Semantic `time` elements retain the original instant and display explicit UTC, including seconds.
- Responsive styles, a skip link, status/alert announcements, visible focus, native keyboard retry and reduced-motion support are included. No external fonts or image services are required.

## Manual verification

1. Start the real backend with an existing approved local database. Open the Vite app, inspect `/api/v1/events` in browser Network tools and compare event names, timestamps and order. Record exact frontend/backend commits. An empty database checks only the empty state; do not seed data as part of this check.
2. Stop the backend and refresh: expect a friendly error. Restart the backend and activate Try again using the keyboard: expect recovery.
3. Use network throttling to inspect loading. Check 360px and 1280px widths for overflow, long names, readable times and keyboard focus; capture screenshots.
4. Run tests in a non-UTC timezone too. PowerShell: `$env:TZ='America/Los_Angeles'; npm test`; remove the temporary variable afterwards with `Remove-Item Env:TZ`.

Automated checks do not replace the real-backend and browser smoke checks. Fresh-checkout installation, real integration, screenshots, independent review and QA must be recorded before accepting SL-7.

## Delivery

All implementation files belong under `frontend/`. A dedicated SL-7 branch/PR is still required; commit, push, merge and Jira transitions are separate human decisions.

## SL-12: seat inventory

From the catalog, activate **View seats** for an event. The inventory view focuses its heading, shows the exact event name, and offers **Back to catalog** and **Refresh seats**. Returning keeps the already loaded catalog and restores focus to that event's View seats action. No routing/state library or new application dependency is used.

### API contract

- `GET /api/v1/events/{eventId}/seats` returns `[{ id: number, label: string, status: "AVAILABLE" | "HELD" }]`; `200 []` is an existing event without seats. The UI preserves the response order and exact label text.
- `404` has a dedicated event-not-found state with a return action. Network errors, other non-2xx responses (including `400`), malformed JSON, invalid shapes/statuses and duplicate IDs show a recoverable error. The UI never displays the server's error body or assumes that an invalid status means Available.
- `src/api/seats.ts` owns transport and runtime validation. `src/SeatInventory.tsx` owns loading, ready, not-found and error states. Abort cleanup plus a response/event guard prevents stale A results appearing under B. Old seats are hidden while refreshing or switching events.
- Available and Held have explicit text, different symbols and border treatments. The inventory is a snapshot from its latest request; **Refresh seats** always performs another authoritative GET. No countdown/hold identifiers are inferred from the response.
- The application sends no inventory mutation requests and does not reserve a seat by displaying it. There are no seat-selection, acquisition, release, booking, automatic polling, price or checkout controls.

### Manual acceptance procedure

1. Run the existing SL-9-capable backend with an approved local/disposable PostgreSQL fixture and start Vite (`npm run dev`). Select an event, inspect its exact relative GET URL in browser Network tools, and compare labels/statuses/order against its response.
2. With the fixture owner controlling an approved disposable seat, check Available, refresh after its hold becomes effective, then refresh after expiry. This should produce Available -> Held -> Available. The frontend must send GET requests only. Do not modify the project's database without the fixture owner's approval.
3. Use delayed responses to check loading; an existing event with no seats to check empty; a deleted/missing event to check 404; stop/restart the backend to check error/retry. Do not delete real events to manufacture an empty or 404 case.
4. Open A with its request delayed, return to the catalog and open B. A's late response must not appear in B. Navigate using Tab/Shift+Tab/Enter, verify heading and return focus, and verify visible focus and announcements.
5. At 360px and 1280px, check long event names/labels, loading, empty, loaded and error states for horizontal overflow and capture screenshots. Record exact frontend/backend revisions and whether responses came from real PostgreSQL or test interception.

### SL-12 verification — 2026-12-26

Implementation prepared in an isolated temporary copy of `frontend/`, because the runtime cannot write `.git` and the shared checkout is being used for SL-10. No Java backend, migrations, CI or root files were changed. Starting checkout was clean on `feature/SL-9-add-seats-hold` at `78e6915`; local `main` and merged PR #11 were confirmed at **`946732d7dc1bd1297669526607d4f557a34649c7`**. The baseline frontend files are identical between that checkout and main; all SL-12 frontend changes are uncommitted. No new frontend commit SHA exists yet. The checked-out branch later changed externally to `feature/sl-10-release-a-single-seat-hold` with a pre-existing backend edit; SL-12 was kept out of that working tree.

| Check | Actual result |
| --- | --- |
| `npm ci --no-audit --no-fund --fetch-retries=0 --fetch-timeout=15000` | PASS in a clean staging directory, 121 packages installed; process-local `NODE_OPTIONS=--use-system-ca`. Node 22.22.3, npm 12.0.2. No dependency or lockfile change. |
| `npm run typecheck` | PASS |
| `npm test` | PASS, **33 tests** in 2 files (13 catalog/navigation, 20 inventory) |
| `npm run build` | PASS, 32 modules transformed; JS 231.43 kB / gzip 71.91 kB, CSS 6.88 kB / gzip 2.27 kB |
| Inventory behavior coverage | Tested loaded/empty/delayed loading/404/network/400/500/invalid JSON/item/status/duplicate IDs, keyboard retry, exact labels and order, Available/Held text, refresh Available -> Held -> Available, late A resolve/reject after B, old-data removal, unmount abort and catalog focus restoration. Status changes here use test responses, not PostgreSQL expiry evidence. |
| 360px / 1280px browser screenshots, keyboard/overflow checks | BLOCKED: installed Edge headless process exited before Playwright could open a page (`Target page, context or browser has been closed`; Crashpad `TransactNamedPipe` closed). No screenshot or browser check is claimed as PASS. DOM keyboard/focus assertions passed in jsdom, which is not a real browser check. |
| Real backend + Vite proxy smoke | BLOCKED: `127.0.0.1:8080` refused connection; Docker API access returned `permission denied` for `dockerDesktopLinuxEngine`. No approved fixture was reachable and no database mutation was attempted. Running backend SHA: unavailable. |
| Local SL-12 branch | BLOCKED: `.git/index.lock` and `.git/FETCH_HEAD` writes denied; escalation request was automatically rejected by the execution policy. The user must create/select the isolated branch before applying the staged frontend work. |

**Remaining before acceptance:** apply staged changes on `feature/SL-12-seat-inventory` (from main), perform the actual browser/screenshots and approved real-backend/fixture checks, record runtime commit SHAs, then obtain independent review/QA. No commit, push, merge or Jira transition was performed. Historical SL-7 results below do not replace the SL-12 checks.

## Verification record — 2026-12-02

Frontend is an uncommitted working tree on `feature/SL-8-add-get-seats-by-event`; backend HEAD is `213f5b9`. Local `main` contains merged SL-5 PR #6 (`d365897`). Backend sources were inspected only and were not changed.

| Check | Observed result |
| --- | --- |
| Dependency install and lockfile | PASS; `npm install --no-audit --no-fund --fetch-retries=0 --fetch-timeout=15000` with process-local `NODE_OPTIONS=--use-system-ca` resolved the sandbox certificate-chain failure |
| `npm run typecheck` | PASS |
| `npm test` | PASS, 11 tests |
| `npm run build` | PASS, 30 modules transformed |
| `npm run dev` | Vite reported ready at 127.0.0.1:5173; cross-command HTTP requests to that server failed, so browser usability and proxy integration are NOT VERIFIED |
| Direct real-backend request | HTTP 200, three events; this does not prove frontend integration |
| Browser checks at 360px / 1280px, screenshots, non-UTC test run | NOT RUN |
| Fresh-checkout `npm ci` | NOT RUN |

Node 22.22.3 and npm 12.0.2 were used. TLS verification was not disabled and no machine-wide npm settings were changed. npm reported that esbuild's postinstall script was blocked; the observed Vite build still passed. Run `npm run dev` in your own local terminal for the manual smoke checks above. No frontend commit, push, PR or Jira transition was performed.
