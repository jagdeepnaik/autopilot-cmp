# SeaQ Studio downloads and update contract

> **Generated copy, do not edit.** The source is the AMC–AutoPilot hub: `~/Projects/Agents/AmcAutoPilotHub/docs/shared/10_SEAQ_STUDIO_DOWNLOADS_API.md`. Edit it there; `tools/sync_shared_docs.py` regenerates this file.

Last checked: 22 December 2026. Owner: AMC (the server owns the contract; SeaQ Studio's publisher adapts to it).

SeaQ Studio is the owner's text-to-speech app (natural Indian English and Hindi voices). AMC serves its installers, the
same way it serves AutoPilot's, and nothing else: SeaQ Studio does not sign in to AMC, sync anything or send anything.
Owner decision, 22 December 2026: **publish SeaQ Studio through AMC's downloads, Android only, with access exactly like
AutoPilot's** (the admin, and the accounts the admin allows). This reverses the earlier decision that AMC holds only
what AutoPilot needs.

On this page:

- [What AMC serves](#what-amc-serves)
- [Who may download](#who-may-download)
- [Routes](#routes)
- [The update check](#the-update-check)
- [Publishing a release](#publishing-a-release)

## What AMC serves

- **Product key:** `seaqstudio`. Its installers are in their own folder of the downloads root,
  `/srv/sites/amc/downloads/seaqstudio/`: `<version>/<file>` and one `manifest.json`. The shapes (`Release`, the
  manifest, the `503` for a broken manifest) are those of
  [02_DIAGNOSTICS_AND_DOWNLOADS_API.md](02_DIAGNOSTICS_AND_DOWNLOADS_API.md#downloads); only the product differs.
- **Platforms:** Android only today (`platform: "android"`, `kind: "apk"`). iPhone is paused until the owner has an
  Apple developer account; desktop is not published. A platform is added by publishing a file for it, with no change
  to this contract.
- **Own namespace** (standing rule: every app has its own): `/api/apps/seaqstudio/v1`. It holds only the public update
  check below, because SeaQ Studio has no AMC sign-in, so it has no app sessions, machines or sync. A SeaQ Studio
  token does not exist; no route here accepts one. AutoPilot's routes and answers are unchanged.
- **Only the latest release** is offered (owner decision, 22 December 2026, as for AutoPilot): the publisher keeps the
  newest version folder and writes a manifest with no previous releases.

## Who may download

- The admin, and accounts whose `canDownloadSeaqStudio` is on
  ([03_ACCOUNTS_AND_MACHINES_API.md](03_ACCOUNTS_AND_MACHINES_API.md#accounts); off by default for every account, the
  admin turns it on per account in create or edit). It is separate from `canDownloadAutoPilot`: each allows only its
  own product.
- Any other signed-in account gets `403 { "error": "Ask the admin to let this account download SeaQ Studio.", "code":
  "DOWNLOAD_NOT_ALLOWED" }` for the list and every file. The website's Downloads page does not show SeaQ Studio's card
  to such an account at all.
- Checked against the account as stored now, never the token, before the request's parameters are read.

## Routes

| Route | Who | Response |
| --- | --- | --- |
| `GET /api/downloads/seaqstudio` | the admin and allowed accounts (website cookie or any signed-in token) | `{ "latest": Release, "previous": [] }`, or `404 { "error": "No SeaQ Studio release has been published yet." }` before the first release; `403 DOWNLOAD_NOT_ALLOWED`; `401` signed out |
| `GET /api/downloads/seaqstudio/files/:version/:fileName` | the same | The file, `Content-Disposition: attachment`; `404` for a version or file name the manifest does not list; `403 DOWNLOAD_NOT_ALLOWED` |
| `DELETE /api/admin/downloads/seaqstudio/:version` | the admin | As AutoPilot's: `200 { "deletion": { "version", "requestedAt", "doneAt": null } }`; `404` unknown version; `409` when it is the only release left. The server's prune job then removes the version |

- SeaQ Studio's deletions are a list of their own (`download_deletions`, product `seaqstudio`): deleting an AutoPilot
  version never hides a SeaQ Studio one, and the reverse.
- Downloads of SeaQ Studio are not counted in AMC's Analytics (its downloads table is AutoPilot's).

## The update check

| Route | Who | Response `200` |
| --- | --- | --- |
| `GET /api/apps/seaqstudio/v1/update/:platform` | public, no sign-in | `{ "platform": "android", "version": "1.0.0", "build": 170, "commit": "fadd6e3", "releasedAt": "…", "downloadUrl": "https://amc.naikio.in/downloads" }`, `Cache-Control: public, max-age=300` |

- `:platform` is `windows`, `macos`, `linux` or `android`; anything else is `400`. It answers `404` when the latest
  release has no file for that platform (every platform but Android today) or nothing is published yet.
- It answers only these fields, never file paths or hashes, and answers every caller, also an account not allowed to
  download SeaQ Studio. `downloadUrl` opens the Downloads page, which says what to do.
- `build` is the release's build number, the commit count of SeaQ Studio's repository at the release commit; a
  client compares it with its own and shows an update notice when the server's is higher. SeaQ Studio does not
  call this route yet; the publisher uses it to confirm the release after publishing.

## Publishing a release

SeaQ Studio's `./dev publish` (run by `./dev version patch|minor|major` after it tags and pushes, or on its own for a
tagged release):

1. Checks the release commit is on `main`, clean and pushed, and builds the **signed release APK** on the Mac with the
   app's own release key (`keystore.properties`, never the debug key). It verifies the signature before publishing and
   names the file `SeaQStudio-<version>-<build>.apk`.
2. Records `bytes` and the full 64-character `sha256`, and the release notes from the `CHANGELOG.md` section of the
   version.
3. Uploads the file to `seaqstudio/<version>.uploading/` on the server, renames it to `<version>/`, writes
   `manifest.json` atomically (`{ "latest": Release, "previous": [] }`) and removes older version folders, holding
   `flock -w 60 /srv/sites/amc/downloads/seaqstudio/.publish.lock` for the swap, the same lock AMC's prune job takes.
4. Asks the public update check above for each published platform and reports "Published <version> (<build>)".

AMC's prune job (`scripts/server/downloads-prune.sh`) handles `seaqstudio/` beside `autopilot/`.
