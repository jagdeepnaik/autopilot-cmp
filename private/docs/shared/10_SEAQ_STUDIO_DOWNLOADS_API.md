# SeaQ Studio Audio downloads and update contract

> **Generated copy, do not edit.** The source is the AMC hub: `~/Projects/Agents/AmcHub/docs/shared/10_SEAQ_STUDIO_DOWNLOADS_API.md`. Edit it there; `tools/sync_shared_docs.py` regenerates this file.

**Type:** reference · **Checked:** 2026-12-29

Owner: AMC (the server owns the contract; SeaQ Studio Audio's publisher adapts to it).

## Overview

AMC serves SeaQ Studio Audio's Android and Windows installers. Anyone signed in with an AMC account can download them from
the Downloads page. The Android and Windows apps can check for a newer version and fetch the latest file without
signing in, so each can update itself. Windows gained this on 29 December 2026 at the owner's request.

## Technical

SeaQ Studio Audio is the owner's text-to-speech app (natural Indian English and Hindi voices). AMC serves its installers, the
same way it serves AutoPilot's, plus the latest Android and Windows files for the app's own in-app update. Since 23 December 2026
SeaQ Studio Audio also signs in to AMC and downloads its voice models: that is a separate contract,
[11_SEAQ_STUDIO_SIGN_IN_AND_MODELS_API.md](11_SEAQ_STUDIO_SIGN_IN_AND_MODELS_API.md), which supersedes this page's
earlier "no sign-in" rule. Nothing on this page changed with it: the update check and the update file stay public.
Owner decision, 22 December 2026: **publish SeaQ Studio Audio through AMC's downloads, Android only, with access exactly like
AutoPilot's** (since 24 December 2026, every signed-in account). This reverses the earlier decision that AMC holds only
what AutoPilot needs. Since 25 December 2026 it is published for Windows too (hub
`docs/decisions/05_SEAQ_STUDIO_IS_PUBLISHED_FOR_ANDROID_AND_WINDOWS.md`), which supersedes "Android only".

On this page:

- [What AMC serves](#what-amc-serves)
- [Who may download](#who-may-download)
- [Routes](#routes)
- [The update check](#the-update-check)
- [The in-app update file](#the-in-app-update-file)
- [Publishing a release](#publishing-a-release)

### What AMC serves

- **Product key:** `seaqstudio`. Its installers are in their own folder of the downloads root,
  `/srv/sites/amc/downloads/seaqstudio/`: `<version>/<file>` and one `manifest.json`. The shapes (`Release`, the
  manifest, the `503` for a broken manifest) are those of
  [02_DIAGNOSTICS_AND_DOWNLOADS_API.md](02_DIAGNOSTICS_AND_DOWNLOADS_API.md#downloads); only the product differs.
- **Platforms:** Android (`platform: "android"`, `kind: "apk"`) and Windows (`platform: "windows"`, `kind: "msi"`),
  in one release. iPhone is paused until the owner has an Apple developer account; macOS and Linux are not published. A
  platform is added by publishing a file for it, with no change to this contract. The first Windows file was published
  with 1.0.8 on 25 December 2026.
- **Own namespace** (standing rule: every app has its own): `/api/apps/seaqstudio/v1`. Besides the public update
  check and the public update file below, it holds SeaQ Studio Audio's sign-in and voice models
  ([11](11_SEAQ_STUDIO_SIGN_IN_AND_MODELS_API.md)). AutoPilot's routes and answers are unchanged.
- **Only the latest release** is offered (owner decision, 22 December 2026, as for AutoPilot): the publisher keeps the
  newest version folder and writes a manifest with no previous releases.

### Who may download

- Every signed-in account (owner decision, 24 December 2026; hub
  `docs/decisions/04_EVERY_ACCOUNT_DOWNLOADS_BOTH_APPS.md`). One AMC login downloads both AutoPilot and SeaQ Studio Audio.
- Signed out, `401`. There is no per-account download permission: `403 DOWNLOAD_NOT_ALLOWED` is no longer answered.

### Routes

| Route | Who | Response |
| --- | --- | --- |
| `GET /api/downloads/seaqstudio` | any signed-in account (website cookie or an AutoPilot token; a SeaQ Studio Audio token is `403 WRONG_APP`, [11](11_SEAQ_STUDIO_SIGN_IN_AND_MODELS_API.md#the-rules)) | `{ "latest": Release, "previous": [] }`, or `404 { "error": "No SeaQ Studio Audio release has been published yet." }` before the first release; `401` signed out |
| `GET /api/downloads/seaqstudio/files/:version/:fileName` | the same | The file, `Content-Disposition: attachment`; `404` for a version or file name the manifest does not list |
| `DELETE /api/admin/downloads/seaqstudio/:version` | the admin | As AutoPilot's: `200 { "deletion": { "version", "requestedAt", "doneAt": null } }`; `404` unknown version; `409` when it is the only release left. The server's prune job then removes the version |

- SeaQ Studio Audio's deletions are a list of their own (`download_deletions`, product `seaqstudio`): deleting an AutoPilot
  version never hides a SeaQ Studio Audio one, and the reverse.
- Downloads of SeaQ Studio Audio are not counted in AMC's Analytics (its downloads table is AutoPilot's).

### The update check

| Route | Who | Response `200` |
| --- | --- | --- |
| `GET /api/apps/seaqstudio/v1/update/:platform` | public, no sign-in | `{ "platform": "android", "version": "1.0.0", "build": 170, "commit": "fadd6e3", "releasedAt": "…", "downloadUrl": "https://amc.naikio.in/downloads", "bytes": 61234567, "sha256": "<64 hex characters>", "fileUrl": "/api/apps/seaqstudio/v1/update/android/file" }`, `Cache-Control: public, max-age=300` |

- `:platform` is `windows`, `macos`, `linux` or `android`; anything else is `400`. It answers `404` when the latest
  release has no file for that platform or nothing is published yet.
- It answers only these fields (no file name, no server path) and answers every caller. `downloadUrl` opens the Downloads page; `bytes`, `sha256` and `fileUrl` describe the one file
  of the latest release for that platform, so the app can download and check it (next section). `fileUrl` is a path
  on the same host, never a full address: `/api/apps/seaqstudio/v1/update/<platform>/file` for `android` and
  `windows`, and left out for any other platform (none is published).
- `build` is the release's build number, the commit count of SeaQ Studio Audio's repository at the release commit; a
  client compares it with its own and shows an update notice when the server's is higher. SeaQ Studio Audio's Android app
  calls this route on start (at most once a day) and from Settings, About; the Windows app uses the same route with
  `windows` for its in-app update (owner request, 29 December 2026); the publisher uses it to confirm the release
  after publishing.

### The in-app update file

Owner decision, 22 December 2026: **public update file.** AMC gives the app the latest Android APK without a sign-in
(decided while SeaQ Studio Audio had none; it stays public now that it has one, so an update never depends on it). Owner
request, 29 December 2026: SeaQ Studio Audio on Windows updates itself in-app, so the latest Windows MSI is public in the
same way. These are the only SeaQ Studio Audio installers reachable without sign-in; the Downloads page and its routes need
a sign-in, as above.

| Route | Who | Response `200` |
| --- | --- | --- |
| `GET /api/apps/seaqstudio/v1/update/android/file` | public, no sign-in | The latest Android APK: `Content-Type: application/vnd.android.package-archive`, `Content-Length`, `Content-Disposition: attachment`, `Cache-Control: private, no-store` |
| `GET /api/apps/seaqstudio/v1/update/windows/file` | public, no sign-in | The latest Windows MSI: `Content-Type: application/x-msi`, and the other headers as for Android |

- **Fixed paths.** Only `android` and `windows` have a file route; `macos` and `linux` answer `404`. They take no
  version, file name or other parameter (a query string is ignored). Each always streams the file the manifest names
  for that platform in the latest release (after the admin's deletions), found inside `seaqstudio/<version>/` of the
  downloads folder and checked to stay inside it. Older releases are never served here; after a new release is
  published the same path serves the new file.
- `404 { "error": … }` when nothing is published, the latest release has no file for that platform, or the file is not
  on the server yet.
- **Rate limit:** 20 requests per 15 minutes per address (`429`), the two routes counted together, apart from the
  update check's 120.
- Not counted in Analytics. The app compares `bytes` and `sha256` from the update check with what it downloaded and
  installs nothing that differs. The APK is also signed with the app's release key, which Android checks when it
  installs.

### Publishing a release

SeaQ Studio Audio's `./dev publish` (run by `./dev version patch|minor|major` after it tags and pushes, or on its own for a
tagged release):

1. Checks the release commit is on `main`, clean and pushed, and builds the **signed release APK** on the Mac with the
   app's own release key (`keystore.properties`, never the debug key). It verifies the signature before publishing and
   names the file `SeaQStudio-<version>-<build>.apk`. It builds the Windows installer from the same commit on the
   Windows build computer, checks the copy's SHA-256 and names it `SeaQStudio-<version>-<build>.msi`. A failed build
   publishes nothing.
2. Records `bytes` and the full 64-character `sha256`, and the release notes from the `CHANGELOG.md` section of the
   version.
3. Uploads the files to `seaqstudio/<version>.uploading/` on the server, renames it to `<version>/`, writes
   `manifest.json` atomically (`{ "latest": Release, "previous": [] }`) and removes older version folders, holding
   `flock -w 60 /srv/sites/amc/downloads/seaqstudio/.publish.lock` for the swap, the same lock AMC's prune job takes.
4. Asks the public update check above for each published platform and reports "Published <version> (<build>)".

AMC's prune job (`scripts/server/downloads-prune.sh`) handles `seaqstudio/` beside `autopilot/`.
