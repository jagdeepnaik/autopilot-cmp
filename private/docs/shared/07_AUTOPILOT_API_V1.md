# AutoPilot API, version 1

> **Generated copy, do not edit.** The source is the AMC–AutoPilot hub: `~/Projects/Agents/AmcAutoPilotHub/docs/shared/07_AUTOPILOT_API_V1.md`. Edit it there; `tools/sync_shared_docs.py` regenerates this file.

**Type:** reference · **Checked:** 2026-12-24

Owner: AMC (the server owns the contract; AutoPilot adapts to it).

## Overview

AutoPilot has its own set of addresses on AMC, so that changes for another app never affect it. This page lists them
and says who may use them.

## Technical

Every app that AMC serves has its own namespace (owner decision, 1 December 2026), so a new app, or a new version of
one, never changes another app's routes. AutoPilot's is **`/api/apps/autopilot/v1`**. Its routes are the
same as the shared ones before it, with the same bodies, answers and errors; only the path changes. The contracts for
what each route does stay where they are: [01_QA_SYNC_API.md](01_QA_SYNC_API.md),
[02_DIAGNOSTICS_AND_DOWNLOADS_API.md](02_DIAGNOSTICS_AND_DOWNLOADS_API.md),
[03_ACCOUNTS_AND_MACHINES_API.md](03_ACCOUNTS_AND_MACHINES_API.md) and
[06_QA_COPIES_AND_REVIEW_API.md](06_QA_COPIES_AND_REVIEW_API.md).

### The rules

- **Only AutoPilot's own sessions.** A signed-in route here accepts only an app token from an AutoPilot sign-in
  (`app_sessions.client = 'autopilot'`). Another app's token, or a website token, gets
  `403 { "code": "WRONG_APP" }`; no token, `401`.
- **Signing in here signs in as AutoPilot.** `POST …/auth/login` sets `client` to `autopilot`; a body naming another app
  is `400 { "code": "WRONG_APP" }`.
- **One source of truth.** Accounts, sessions, machines and the Q&A database are the same as everywhere else: a sign-in
  here is the same session as one on the shared path, and a token from either works on the other (until the shared
  paths go).
- **The shared paths stay** for AutoPilot builds before 1.12.0. They will be removed once Analytics shows no build
  using them, as a separate, announced change.

### Routes

| Version 1 path (`/api/apps/autopilot/v1` +) | Shared path before it | Sign-in |
| --- | --- | --- |
| `POST /auth/login` | `POST /api/auth/app/login` | no |
| `POST /auth/refresh` | `POST /api/auth/app/refresh` | refresh token |
| `POST /auth/logout` | `POST /api/auth/app/logout` | refresh token |
| `POST /auth/change-password` | `POST /api/auth/app/change-password` | yes |
| `POST /auth/browser-link` | `POST /api/auth/app/browser-link` | yes |
| `GET /update/:platform` | `GET /api/app/:platform` | no |
| `GET /update/:platform/file`, `GET /update/files/:version/:fileName` | none (new in this namespace only, [02](02_DIAGNOSTICS_AND_DOWNLOADS_API.md#downloads), "In-app update") | yes |
| `GET /qa/banks` | `GET /api/qa/banks` | yes |
| `GET /qa/banks/:bank/entries` | `GET /api/qa/banks/:bank/entries` | yes |
| `POST /qa/banks/:bank/submissions` | `POST /api/qa/banks/:bank/submissions` | yes |
| `PUT /qa/banks/:bank/copy` | `PUT /api/qa/banks/:bank/copy` | yes |
| `POST /diagnostics/runs` | `POST /api/diagnostics/runs` | yes |
| `PUT /smy/profiles` | none (new in this namespace only, [08](08_SMY_PROGRESS_API.md#sending-progress-autopilot)) | yes |
| `GET /smy/profiles`, `GET /smy/profiles/:id` | `GET /api/smy/profiles…`, but scoped to the caller ([08](08_SMY_PROGRESS_API.md#reading-progress-in-autopilot)) | yes |
| `…/live/…` | none (new in this namespace only, [09](09_LIVE_ASSESSMENT_API.md)) | yes, own account |
| `GET`, `POST`, `PATCH /admin/accounts…`, `GET`, `POST /admin/machines…` | the same under `/api/admin` | yes, admin |

Anything else of the shared API (for example `GET /api/qa/submissions`) is also reachable under the namespace with the
same rules. AutoPilot's phone app (Android and iOS, owner decision, 1 December 2026) uses the Q&A review routes of
[06](06_QA_COPIES_AND_REVIEW_API.md#the-reviewer-permission) under `/qa/…` here when a reviewer signs in.
