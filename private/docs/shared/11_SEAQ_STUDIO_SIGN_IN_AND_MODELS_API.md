# SeaQ Studio Audio sign-in and voice models contract

> **Generated copy, do not edit.** The source is the AMC hub: `~/Projects/Agents/AmcHub/docs/shared/11_SEAQ_STUDIO_SIGN_IN_AND_MODELS_API.md`. Edit it there; `tools/sync_shared_docs.py` regenerates this file.

**Type:** reference · **Checked:** 2026-12-29

Owner: AMC (the server owns the contract; SeaQ Studio Audio adapts to it).

## Overview

SeaQ Studio Audio signs in to AMC with the same account as AutoPilot. Only the admin creates accounts; there is no sign-up
in either app. One email and password work in both.

Each phone or computer must be approved by the admin before SeaQ Studio Audio can use it, the same way AutoPilot's
computers are. The approval is per app: a phone already approved for AutoPilot still waits for the admin before SeaQ
Studio works on it. Each approved app on each device counts as one machine toward the account's limit.

Once signed in on an approved device, any account can list the voice models that AMC keeps and download them into the
app. The files are large (up to about 2.4 GB), so a download that stops can carry on from where it stopped.

The admin sees SeaQ Studio Audio's devices beside AutoPilot's computers, each marked with its app, sees who is signed in to
SeaQ Studio Audio and can sign a device out, and turns each voice model on or off on a Models page.

The update check and the latest Android and Windows files for the in-app update stay public, as in
[10_SEAQ_STUDIO_DOWNLOADS_API.md](10_SEAQ_STUDIO_DOWNLOADS_API.md). The owner's decision of 23 December 2026 is
recorded in the hub's `docs/decisions/01_SEAQ_STUDIO_SIGNS_IN_TO_AMC.md`.

## Technical

On this page:

- [The rules](#the-rules)
- [Routes](#routes)
- [Signing in](#signing-in)
- [Waiting for approval](#waiting-for-approval)
- [Refresh, sign-out and password change](#refresh-sign-out-and-password-change)
- [The signed-in account](#the-signed-in-account)
- [Voice models](#voice-models)
- [Downloading a file](#downloading-a-file)
- [Admin routes](#admin-routes)
- [Storage on the server](#storage-on-the-server)
- [Errors](#errors)
- [Rate limits](#rate-limits)

### The rules

- **Own namespace:** `/api/apps/seaqstudio/v1` (standing rule: every app has its own). A signed-in route here accepts
  only an app token from a SeaQ Studio Audio sign-in (`app_sessions.client = 'seaqstudio'`). An AutoPilot token or a
  website token gets `403 { "code": "WRONG_APP" }`; no token, `401`.
- **SeaQ Studio Audio's tokens work only here.** Every other route of AMC (the website's, the shared `/api/…` paths,
  AutoPilot's namespace and `GET /api/downloads/…`) answers a SeaQ Studio Audio token with `403 WRONG_APP`. A SeaQ Studio Audio
  refresh token refreshes or signs out only through this namespace; AutoPilot's refresh and the shared
  `/api/auth/app/refresh` treat it as unknown.
- **Same accounts and the same session rules** as AutoPilot ([03](03_ACCOUNTS_AND_MACHINES_API.md),
  [04](04_SIGN_IN_AND_SESSIONS.md#app-sessions)): access token 15 minutes, rotating refresh token (30 days unused,
  reuse revokes the session), session at most 90 days, every request checks the session, its device and the account.
  Disabling the account, resetting its password or revoking the device ends SeaQ Studio Audio's sessions too.
- **Devices are per app.** A machine record belongs to one app (`app`: `autopilot` or `seaqstudio`). SeaQ Studio Audio
  computes its own `machineId` with its own prefix, so the same phone is a different machine for each app. The admin
  approves it separately; the admin's own devices are approved straight away, as for AutoPilot.
- **Machine limit:** each approved machine counts once, whatever its app. A phone with both apps approved uses two of
  the account's limit (owner decision, 23 December 2026).
- **Who may use the models:** any account signed in to SeaQ Studio Audio on a device approved for SeaQ Studio Audio (owner
  decision, 24 December 2026; hub `docs/decisions/02_SEAQ_STUDIO_MODELS_NEED_ONLY_SIGN_IN.md`). No per-account
  permission applies to the models, or to the installer on the website's Downloads page
  ([10](10_SEAQ_STUDIO_DOWNLOADS_API.md#who-may-download)).

### Routes

All under `/api/apps/seaqstudio/v1`.

| Route | Sign-in | Purpose |
| --- | --- | --- |
| `POST /auth/login` | no | Sign in on this device ([Signing in](#signing-in)) |
| `POST /auth/refresh` | refresh token | A new token pair |
| `POST /auth/logout` | refresh token | Ends the session; always `204` |
| `POST /auth/change-password` | yes (also while a new password is required) | As AutoPilot's |
| `GET /me` | yes | The account, the device and whether it may download the models |
| `GET /models` | yes | The voice models catalogue |
| `GET /models/:modelId/files/:sha256` | yes | One file of a model, with `Range` support |
| `GET /update/:platform` | no | The public update check (10, unchanged) |
| `GET /update/android/file`, `GET /update/windows/file` | no | The latest Android APK or Windows MSI (10) |

There is no "Open AMC" browser link for SeaQ Studio Audio.

### Signing in

`POST /auth/login` takes `{ "email", "password", "deviceName", "machineId", "platform", "client"? }` (strict: an
unknown field is `400`).

| Field | Rule |
| --- | --- |
| `email` | 1 to 254 characters, trimmed |
| `password` | 1 to 1,024 characters; never stored or logged |
| `deviceName` | 1 to 60 characters, for example `SeaQ Studio Audio on Android`; the admin sees it as the device's label |
| `machineId` | 64 lowercase hex: SHA-256 of `"seaqstudio-machine-v1:"` + the platform identifier (Android `Settings.Secure.ANDROID_ID`; desktop as AutoPilot's identifiers in [04](04_SIGN_IN_AND_SESSIONS.md#machine-id-per-platform)). Only the hash leaves the device |
| `platform` | `windows`, `macos`, `linux`, `android` or `ios` |
| `client` | absent or `"seaqstudio"`; any other value is `400 { "code": "WRONG_APP" }` |

Every request also carries `X-SeaQStudio-App-Version` (for example `1.0.0+build.170.gfadd6e3`), stored with the
session and shown to the admin.

Order of checks, as AutoPilot's: the password (`401 { "error": "Invalid email or password" }`, the same for an unknown
email), a disabled account (`403 ACCOUNT_DISABLED`), then the device:

- **New device:** recorded as `pending` for this account and app, answer `403 MACHINE_PENDING`. The admin's own is
  approved at once instead.
- **Pending:** `403 MACHINE_PENDING`. **Revoked:** `403 MACHINE_REVOKED`.
- **A `machineId` this account already uses for another app:** `400 { "code": "MACHINE_ID_OTHER_APP" }`. A correct
  app never sends one, because each app hashes with its own prefix.
- **Approved:** `200 AppSession`:

```json
{
  "accessToken": "<JWT>",
  "accessTokenExpiresIn": 900,
  "refreshToken": "<64 hex>",
  "refreshTokenExpiresAt": "2027-01-22T10:00:00.000Z",
  "user": { "id": "u_…", "name": "…", "role": "seafarer", "canReviewQa": false },
  "machine": { "id": "m_…", "status": "approved" },
  "mustChangePassword": false
}
```

The app keeps the refresh token in the platform's secure storage (Android Keystore-backed storage) and the access
token in memory only.

### Waiting for approval

There is no separate enrolment call: the sign-in itself records the device. While the app shows "Waiting for the
admin's approval", it keeps the typed email and password in memory only (never on disk) and repeats the same
`POST /auth/login` every 30 seconds, for at most 10 minutes, then stops and offers **Try again**. A `403` does not count
toward the sign-in limit, so waiting never locks the account out. When the admin approves the device, the next attempt
answers `200`. Leaving the screen forgets the password.

### Refresh, sign-out and password change

- `POST /auth/refresh { "refreshToken" }`: as AutoPilot's ([04](04_SIGN_IN_AND_SESSIONS.md#tokens-and-lifetimes)),
  for SeaQ Studio Audio's sessions only. `200 AppSession` with a new refresh token (save it before using the access token);
  any failure, including a token of another app's session, is `401 "Your session has ended. Sign in again."` and
  changes nothing.
- `POST /auth/logout { "refreshToken" }`: ends the SeaQ Studio Audio session the token belongs to; always `204`.
- `POST /auth/change-password { "currentPassword", "newPassword" }`: `204`; the session in use carries on, every other
  session of the account (both apps and the website) ends. Errors as in [03](03_ACCOUNTS_AND_MACHINES_API.md).

### The signed-in account

`GET /me` answers:

```json
{
  "user": { "id": "u_…", "name": "…", "role": "seafarer" },
  "machine": { "id": "m_…", "label": "SeaQ Studio Audio on Android", "platform": "android", "status": "approved" },
  "canDownloadModels": true
}
```

`canDownloadModels` is always `true` since 24 December 2026: every signed-in session on an approved device may use the
models. It stays for SeaQ Studio Audio 1.0.3 and earlier, which hide the model downloads when it is `false` or missing.

### Voice models

`GET /models` answers `200`, `Cache-Control: private, no-store`:

```json
{
  "updatedAt": "2026-12-23T12:00:00.000Z",
  "models": [
    {
      "id": "kokoro-v1.0",
      "name": "Kokoro 82M",
      "engine": "kokoro",
      "languages": ["en", "hi"],
      "version": "1.0",
      "licence": "Apache-2.0",
      "licenceFile": "LICENSE",
      "attribution": "Kokoro-82M by hexgrad; ONNX files from kokoro-onnx",
      "totalBytes": 353731616,
      "files": [
        {
          "path": "kokoro-v1.0.onnx",
          "bytes": 325505369,
          "sha256": "beb0d1848dee9a49da392cc3df26958d46cfa35d321edf434f52949153f0df3a",
          "url": "/api/apps/seaqstudio/v1/models/kokoro-v1.0/files/beb0d1848dee9a49da392cc3df26958d46cfa35d321edf434f52949153f0df3a"
        }
      ]
    }
  ]
}
```

- Only models the admin has turned on are listed, in the catalogue's order.
- `id`: 1 to 64 characters, lower-case letters, digits, `.` and `-`, starting with a letter or digit. `engine` names
  the app's engine (`kokoro`, `indic-tiny`, `supertonic`, `svara`, `voxcpm2`, `indic-speak`, `ming`,
  `phonon`). `languages`: lower-case language codes.
  `version`: the model's own version, a short string.
- `files`: every file the engine needs, with `path` relative to the model's own folder in the app (forward slashes,
  no `..`, no leading `/`). The licence file (`licenceFile`, one of the `path`s) and any notice files are among them
  and must be installed with the model. `url` is a path on the same host, never a full address.
- `bytes` and `sha256` (64 lowercase hex) describe each file exactly. The app checks both after downloading and
  installs nothing that differs.
- `updatedAt`: when the catalogue was last published.
- `503 { "error": "The voice models are not available right now. Try again later." }` when the catalogue is missing or
  does not pass validation (a warning is logged on the server).

### Downloading a file

`GET /models/:modelId/files/:sha256` streams one file of an enabled model.

- `:modelId` follows the `id` rule above and `:sha256` is 64 lowercase hex; anything else is `400`. A model that is
  unknown or turned off, or a hash that is not one of that model's files, is `404 { "error": "That file is not
  available." }`. A file listed but not on the server yet is also `404`.
- `200` with `Content-Type: application/octet-stream`, `Content-Length`, `Content-Disposition: attachment` with
  the last part of `path` as the file name (quoted when it needs to be), `Accept-Ranges: bytes`, `ETag: "<sha256>"` (strong), `Last-Modified` and
  `Cache-Control: private, no-store`.
- **Resume:** `Range: bytes=<first>-<last>`, `bytes=<first>-` or `bytes=-<suffix>` answers `206` with `Content-Range:
  bytes <first>-<last>/<size>`. A range outside the file is `416` with `Content-Range: bytes */<size>`. Several ranges
  in one request are answered with the whole file (`200`). `If-Range: "<sha256>"` resumes only while the file is
  unchanged; with any other value the whole file is sent.
- The app downloads to a temporary file, resumes with `Range: bytes=<bytes it has>-` and `If-Range`, checks size and
  hash, then moves the file into place.
- Downloads are not counted in AMC's Analytics.

### Admin routes

Admin only (role read from the database), from the website or an approved AutoPilot session, like the other
`/api/admin` routes. Changes are written to the audit log.

| Route | Answer |
| --- | --- |
| `GET /api/admin/machines?status=&app=&page=&pageSize=` | As in [03](03_ACCOUNTS_AND_MACHINES_API.md#admin-routes-website-and-app), each `Machine` with `app` (`autopilot` or `seaqstudio`); `app` filters by it |
| `POST /api/admin/machines/:id/approve`, `…/revoke` | As in 03, for either app; the limit counts both apps' approved machines |
| `GET /api/admin/app-sessions?app=&page=&pageSize=` | `{ "sessions": [AppSessionInfo], "page", "pageSize", "total" }`: live sessions only (not ended, not expired), the most recently used first. `app` is `autopilot` or `seaqstudio` (all when absent); `pageSize` defaults to 20, at most 50 |
| `POST /api/admin/app-sessions/:id/revoke` | `{ "session": AppSessionInfo }`; ends that session at once (`revoke_reason = 'admin_revoked'`); `404` for an unknown or ended session |
| `GET /api/admin/seaqstudio/models` | `{ "available": boolean, "updatedAt": string \| null, "models": [AdminModel] }`; `available` is `false` when the catalogue is missing or invalid (then `models` is `[]`) |
| `PATCH /api/admin/seaqstudio/models/:modelId` | `{ "enabled": boolean }` → `{ "model": AdminModel }`; `404` for a model not in the catalogue |

`AppSessionInfo`: `{ "id", "app", "account": { "id", "name", "email" }, "machine": { "id", "label", "platform" },
"appVersion", "signedInAt", "lastUsedAt", "expiresAt" }`. No token, hash or machine identifier.

`AdminModel`: the catalogue fields (`id`, `name`, `engine`, `languages`, `version`, `licence`, `licenceFile`,
`attribution`, `totalBytes`) plus `enabled`, `source` (the upstream the files came from) and `files: [{ "path",
"bytes", "sha256", "present" }]`, where `present` says whether the file is on the server.

### Storage on the server

- A read-only folder mounted into the app (`SEAQSTUDIO_MODELS_DIR`; on the home server `/srv/sites/amc/models`,
  mounted at `/app/models`). AMC never writes there.
- `catalogue.json`: `{ "schemaVersion": 1, "updatedAt", "models": [ { "id", "name", "engine", "languages",
  "version", "licence", "licenceFile", "attribution", "source", "enabled", "files": [{ "path", "bytes", "sha256" }] }
  ] }`. `enabled` is the starting state; the admin's choice on the Models page (`seaqstudio_models`) wins.
- `blobs/<sha256>`: each file once, named by its hash, so a file two models share is stored once. A request never
  names a path on disk: AMC finds the hash in the catalogue and serves `blobs/<sha256>`, checked to stay inside the
  folder.
- **Publishing models** (from the Mac, over SSH): upload new blobs first, then replace `catalogue.json` atomically
  (write `catalogue.json.new`, then rename). Each model's files must include its licence file. A model whose licence
  does not allow redistribution is never published.

### Errors

`{ "error": "<sentence>", "code"?: "<CODE>" }`, as in 03 and 04.

| Status | `code` | When |
| --- | --- | --- |
| `400` | `WRONG_APP` | A sign-in body naming another app |
| `400` | `MACHINE_ID_OTHER_APP` | A `machineId` this account already uses for another app |
| `400` | — | Body or parameters outside the schema |
| `401` | — | No token, a bad or expired token, an ended session, a revoked device, a disabled account; any refresh failure |
| `403` | `WRONG_APP` | Another app's token or a website token on this namespace; a SeaQ Studio Audio token anywhere else |
| `403` | `ACCOUNT_DISABLED`, `MACHINE_PENDING`, `MACHINE_REVOKED` | Sign-in, after a correct password |
| `403` | `PASSWORD_CHANGE_REQUIRED` | Any route but `change-password` and `logout` while a new password is required |
| `404` | — | An unknown or turned-off model, a file not in the model, or a file not on the server |
| `416` | — | A range outside the file |
| `429` | — | A rate limit |
| `503` | — | The catalogue is missing or invalid |

### Rate limits

Over 15 minutes, `429 { error }` with `RateLimit` headers, as in [04](04_SIGN_IN_AND_SESSIONS.md#rate-limits).

| Routes | Limit | Key |
| --- | --- | --- |
| `POST /auth/login` | 10 failures (`2xx` and `403` do not count), shared with AutoPilot's sign-in | address |
| `POST /auth/refresh`, `/auth/logout` | 60, shared with AutoPilot's | address |
| `POST /auth/change-password` | 10 | address |
| `GET /me`, `GET /models` | 120 | account |
| `GET /models/:modelId/files/:sha256` | 600 (each resumed piece counts once) | account |
