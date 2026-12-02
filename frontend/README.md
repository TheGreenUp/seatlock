# SeatLock frontend — SL-7

React + TypeScript + Vite event catalog. The application uses the real API; mock responses exist only in tests.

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
