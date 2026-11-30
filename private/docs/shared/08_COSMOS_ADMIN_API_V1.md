# Cosmos app API, version 1

> **Generated copy, do not edit.** The source is the Cosmos–AutoPilot hub: `~/Projects/Agents/CosmosAutoPilotHub/docs/shared/08_COSMOS_ADMIN_API_V1.md`. Edit it there; `tools/sync_shared_docs.py` regenerates this file.

Last checked: 1 December 2026. Owner: Cosmos (the server owns the contract; the Cosmos app adapts to it).

The Cosmos app (the admin's app on Android, iPhone and desktop) has its own namespace, **`/api/apps/cosmos-admin/v1`**
(owner decision, 1 December 2026; see [07_AUTOPILOT_API_V1.md](07_AUTOPILOT_API_V1.md) for why). Its routes are the
shared ones before it, with the same bodies, answers and errors; only the path changes. What each route does is in
[01_QA_SYNC_API.md](01_QA_SYNC_API.md), [02_DIAGNOSTICS_AND_DOWNLOADS_API.md](02_DIAGNOSTICS_AND_DOWNLOADS_API.md),
[03_ACCOUNTS_AND_MACHINES_API.md](03_ACCOUNTS_AND_MACHINES_API.md) and
[05_SERVER_HEALTH_API.md](05_SERVER_HEALTH_API.md).

## The rules

- **Only the Cosmos app's own sessions** (`app_sessions.client = 'cosmos-admin'`, the admin only). AutoPilot's token or a
  website token gets `403 { "code": "WRONG_APP" }`; no token, `401`.
- **Signing in here signs in as the Cosmos app** (`client` is `cosmos-admin`; the admin only, `403 ADMIN_ONLY` otherwise,
  as before). A body naming another app is `400 { "code": "WRONG_APP" }`.
- **One source of truth**, as for AutoPilot: the same accounts, sessions, machines and data.
- **The shared paths stay** for Cosmos app builds before 0.3.0, until no build uses them.

## Routes

| Version 1 path (`/api/apps/cosmos-admin/v1` +) | Shared path before it |
| --- | --- |
| `POST /auth/login`, `/auth/refresh`, `/auth/logout`, `/auth/change-password`, `/auth/browser-link` | `/api/auth/app/…` |
| `GET /update/:platform` | `GET /api/app/cosmos-app/:platform` |
| `GET /dashboard` | `GET /api/dashboard` |
| `/qa/…` (banks, entries, problems, submissions and their decisions) | `/api/qa/…` |
| `/diagnostics/…` | `/api/diagnostics/…` |
| `/downloads/…` | `/api/downloads/…` |
| `/admin/…` (accounts, machines, analytics, build, downloads, projects docs, server health) | `/api/admin/…` |
