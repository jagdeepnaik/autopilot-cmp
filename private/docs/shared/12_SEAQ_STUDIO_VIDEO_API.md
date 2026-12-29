# SeaQ Studio Video contract

> **Generated copy, do not edit.** The source is the AMC hub: `~/Projects/Agents/AmcHub/docs/shared/12_SEAQ_STUDIO_VIDEO_API.md`. Edit it there; `tools/sync_shared_docs.py` regenerates this file.

**Type:** reference · **Checked:** 2026-12-29

Owner: AMC (the server owns the contract; SeaQ Studio Video adapts to it). **Status: built on a practice server, not on
the live server.**

## Overview

SeaQ Studio Video (the video maker) signs in to AMC with the same accounts as AutoPilot and SeaQ Studio Audio. Only the
admin creates accounts. The admin approves each computer for this app before it works, and each approved computer counts
toward the account's limit.

Once signed in, the app downloads the voice models AMC keeps for SeaQ Studio Audio, the tools it needs, and its own
updates. People can share packs of videos with each other. A pack holds drawings, which are program code, so the admin
must approve every pack before anyone else can see or download it. The pack shows who shared it.

After a sign-in the app works without the internet for 30 days, then asks to reach AMC again.

## Technical

### The rules

- Namespace `/api/apps/seaqstudiovideo/v1`, client `seaqstudiovideo`. Its tokens work nowhere else; other apps' and
  website tokens get `403 { "code": "WRONG_APP" }` here.
- Sign-in, approval, refresh, sign-out, password change, errors and rate limits are those of
  [11](11_SEAQ_STUDIO_SIGN_IN_AND_MODELS_API.md#signing-in), except:
    - `machineId` is the SHA-256 of `"seaqstudiovideo-machine-v1:"` + the platform identifier.
    - `platform` is `windows` or `macos`; any other answers `400` (validation error on `platform`).
    - The version header is `X-SeaQStudioVideo-App-Version`.
- **Offline use** is the app's own rule: it opens for 30 days after the last answer from AMC. An answer of `401`, or
  `403` `MACHINE_REVOKED` or `ACCOUNT_DISABLED`, locks it at once.

### Routes

All under `/api/apps/seaqstudiovideo/v1`; all but `/auth/*` need a session on an approved computer.

| Route | Purpose |
| --- | --- |
| `POST /auth/login`, `/refresh`, `/logout`, `/change-password` | As 11 |
| `GET /me` | `{ user: { id, name, role }, machine }` |
| `GET /models`, `GET /models/:modelId/files/:sha256` | Exactly 11's catalogue and files (the same folder and on/off switches), with `url` under this namespace |
| `GET /update/:platform` | `{ platform, version, build, releasedAt, notes, bytes, sha256, fileUrl }` for the latest release's `seaqupdate` file (`windows` or `macos`); `404` when none |
| `GET /update/:platform/file` | That file |
| `GET /tools/:sha256` | A tool download the app already knows by hash; `404` when AMC does not keep it. The app downloads its tools only from here, never from another site |
| `GET /packs` | `{ packs: [Pack] }`: approved packs, newest first, and the caller's own in any state |
| `POST /packs?title=` | Body: the pack file (`application/octet-stream`, at most 30 MB). `201 { pack: Pack }`, state `pending` (the admin's own is `approved`). `409` when the same file is already there or the caller already shares 20 packs; `400` when it is not a library pack; `429` over 10 uploads in 15 minutes; `503 { "code": "BUSY" }` with `Retry-After: 60` while AMC checks another pack |
| `GET /packs/:id/file` | The pack file: approved packs for anyone, others only for their sharer or the admin |
| `DELETE /packs/:id` | The sharer or the admin withdraws a pack; `204` |

`Pack`: `{ id, title, sharedBy, mine, state: "pending" | "approved" | "rejected", series: [{ title, videos }],
videos, drawings, bytes, sha256, createdAt }`. `sharedBy` is the account's name, never the email.

### Pack files

Gzipped JSON `{ "details": { "kind": "shared-library", "title" }, "files": { "<path>": "<base64>" } }`. AMC accepts only
`scripts/<name>.json`, `library/<name>.js`, `library3d/<name>.(mp4|json)`, `maker/thumbnails.json` and
`maker/arrangement.json`; never a Python, shell or app file. At most 2,000 files and 120 MB unpacked, and at most 20
packs per account (delete one to share another). AMC checks one pack at a time, because a check holds the unpacked
pack in memory; on `503 BUSY` a client waits `Retry-After` seconds and tries again. The app checks the
downloaded bytes against `sha256` from `GET /packs`, asks the person before adding anything, and never replaces a file
of theirs that differs without their yes.

### Admin routes

| Route | Purpose |
| --- | --- |
| `GET /api/admin/seaqstudiovideo/packs?state=` | `{ packs: [Pack] }`, any state |
| `GET /api/admin/seaqstudiovideo/packs/:id/files` | `{ files: [{ path, bytes, text }] }`, so the admin reads every drawing before deciding (`text` is null for clips); `503 BUSY` as for uploads |
| `GET /api/admin/seaqstudiovideo/packs/:id/file` | The pack file |
| `POST /api/admin/seaqstudiovideo/packs/:id/approve`, `…/reject` | `{ pack }`; audited |

Computers and sessions use 11's admin routes with `app=seaqstudiovideo`.

### Storage

Packs are kept in PostgreSQL (`video_library_packs`), so the nightly backup holds them. Releases are published like
other apps': `DOWNLOADS_DIR/seaqstudiovideo/manifest.json` and `<version>/<file>`, with `zip` (first install) and
`seaqupdate` (in-app update, signed with the owner's key) files. The website's Downloads lists and serves only the
`zip`; the `seaqupdate` file is listed and served only through `GET /update/:platform` and its `fileUrl` (owner, 29
December 2026). Tools are files named by hash in
`SEAQSTUDIO_VIDEO_DIR/tools/` (default `/app/video`), listed in `tools.json`
(`{ "tools": [{ "platform", "sha256", "name", "licence", "source" }] }`, `platform` being `windows` or `macos`). AMC
keeps every tool the app's set-up screen needs, each platform's own builds (Java, FFmpeg, the picture maker, the Mac's
drawing browser and voice programs, and the optional Ollama and Blender), so a new computer downloads nothing from
elsewhere. Each platform has its own `zip` and `seaqupdate` file in a release, listed for that platform only; Node is
inside each zip.

### Device limit (built with this app, not live yet)

Each account has its own limit (1 to 20), set on the Accounts page. A new account starts with the admin's default
(`GET`/`PUT /api/admin/account-defaults`, `{ "defaultMachineLimit": n }`; 3 until changed). A limit may be lowered
below the computers in use: those keep working and no new one is approved. This replaces the refusal described in
[03_ACCOUNTS_AND_MACHINES_API.md](03_ACCOUNTS_AND_MACHINES_API.md) once AMC releases it.
