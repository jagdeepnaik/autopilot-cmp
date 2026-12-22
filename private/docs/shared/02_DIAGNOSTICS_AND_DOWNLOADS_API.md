# Routine diagnostics and app downloads contract

> **Generated copy, do not edit.** The source is the AMC–AutoPilot hub: `~/Projects/Agents/AmcAutoPilotHub/docs/shared/02_DIAGNOSTICS_AND_DOWNLOADS_API.md`. Edit it there; `tools/sync_shared_docs.py` regenerates this file.

Last checked: 22 December 2026. Owner: AMC (the server owns the contract; AutoPilot adapts to it).

Two more connections between AutoPilot and AMC, both using the app sign-in from
[01_QA_SYNC_API.md](01_QA_SYNC_API.md#signing-in):

- **Routine diagnostics:** AutoPilot writes a detailed log of every routine run to a local file and, when signed in,
  uploads finished runs to AMC, where admins read them to fix stuck routines (Chrome needing a refresh, a video
  that never plays).
- **Downloads:** AMC serves the installers of two products: every AutoPilot release, and SeaQ Studio's
  ([10_SEAQ_STUDIO_DOWNLOADS_API.md](10_SEAQ_STUDIO_DOWNLOADS_API.md)), each for the admin and the accounts the admin
  allowed. Accounts download them from the AMC website.

On this page:

- [Run logs on the computer](#run-logs-on-the-computer)
- [What a run log may contain](#what-a-run-log-may-contain)
- [Uploading run logs](#uploading-run-logs)
- [Reading run logs (AMC website)](#reading-run-logs-amc-website)
- [Downloads](#downloads)
- [Publishing a release](#publishing-a-release)

## Run logs on the computer

- One file per run: `~/.autopilot/logs/runs/<YYYY-MM-DD>/<runId>.jsonl` (`%USERPROFILE%\.autopilot\…` on Windows),
  one JSON object per line, UTF-8. `runId` is a UUID made when the run starts.
- Written as the run happens and flushed at least every second, so a run that hangs or crashes still leaves its log.
- Always on, whether or not the user is signed in to AMC. Local files older than 30 days are deleted at start-up.
- The first line is the run header, the last the run end; everything between is an event:

```json
{ "type": "run.start", "runId": "…", "at": "2026-11-28T10:00:00.000Z", "routineKind": "CourseAutomation", "routineName": "SMY", "appVersion": "1.1.0+build.170.gfadd6e3", "os": "macOS 26.1 arm64", "settings": { "assessmentMode": "Automatic" } }
{ "type": "event", "at": "2026-11-28T10:00:03.120Z", "seq": 14, "level": "info", "source": "video", "event": "video.state", "data": { "state": "paused", "currentTime": 0, "duration": 612.4, "readyState": 1, "networkState": 2, "errorCode": null, "muted": true } }
{ "type": "run.end", "at": "2026-11-28T10:42:10.000Z", "outcome": "StoppedByUser", "events": 2310, "durationMs": 2530000 }
```

- `source` is one of `routine`, `page`, `video`, `extension`, `bridge`, `answers`, `click`, `keys`, `app`, `sync`.
- `level` is `debug`, `info`, `warn` or `error`. Every routine step, every decision and its reason, every message to and
  from the extension, every video state change, every wait (with how long), every retry, stall and pause, and every
  caught error is an event.

## What a run log may contain

AutoPilot's privacy rules (its `AGENTS.md`) still apply to logs:

| Allowed | Never |
| --- | --- |
| Routine kind, name and settings; step names; decisions and their reasons; timings and counts | Page addresses (URLs), page titles or page text |
| Video and page **state** (playing, paused, times, ready and network state, error codes, element found or not) | Anything typed, passwords, cookies, tokens, course-site account names or emails |
| A target's label (up to 40 characters), change hashes, question **keys** (`questionKey`) | Question, option or answer **text**, screenshots |
| Extension and bridge connection state, message types and sizes | Personal details from AMC or the computer (user names, paths with user names) |
| Error class and a safe one-line message (no stack traces with paths) | |

AutoPilot strips these before writing, not only before uploading, and `data` values are numbers, booleans, `null` or
strings of at most 200 characters.

## Uploading run logs

`POST /api/diagnostics/runs`, any signed-in app account, after a run ends (and at start-up for runs not yet sent):

- Body: the run log file's lines, wrapped as JSON: `{ "runId", "header": <run.start object>, "events": [<event>…],
  "end": <run.end object or null if the app stopped mid-run> }`. Sent with `Content-Encoding: gzip`.
- At most 10 MB once inflated and 50,000 events per run; a longer run uploads its first 49,000 and last 1,000 events
  and sets `"truncated": true` in the body.
- **Shape rules** (anything else is `400` and nothing is stored): objects are strict (no unknown fields);
  `header.runId` equals `runId`; `seq` rises strictly within a run; `data` and `settings` are flat objects of at most
  50 keys, each key at most 64 characters; `event` at most 100 characters, `routineKind` 60, `routineName` 200,
  `appVersion` and `os` 100, `outcome` 60. Only this route accepts `Content-Encoding: gzip`; other routes answer
  `415` to a gzip body.
- Response `200 { "runId", "status": "stored" | "duplicate" }`; `runId` is unique per account, so a retry is safe.
- `400` for a malformed body, `413` when too large, `401` and `429` as in the Q&A contract.
- AutoPilot marks a run sent after `stored` or `duplicate`, keeps local files for 30 days either way, and never uploads
  while signed out. Upload failures never affect a routine.
- AMC keeps uploaded runs for 90 days, then deletes them.

## Reading run logs (AMC website)

Admin only, checked on the server.

| Route | Purpose |
| --- | --- |
| `GET /api/diagnostics/runs?routineKind=&outcome=&page=&pageSize=` | `{ "runs": [RunSummary], "page", "pageSize", "total" }`, newest first, `pageSize` at most 50 |
| `GET /api/diagnostics/runs/:id` | `{ "run": RunSummary }` (the same as a list item); `404` when unknown |
| `GET /api/diagnostics/runs/:id/events?level=&source=&after=&limit=` | `{ "events": [Event], "nextAfter", "hasMore" }`, in `seq` order, `limit` at most 1,000 |
| `GET /api/diagnostics/runs/:id/download` | The whole run as `<runId>.jsonl` |
| `DELETE /api/diagnostics/runs/:id` | Deletes a run; `204` |

Events come back with `"type": "event"`; `level` and `source` accept comma-separated lists, and `outcome=none` lists
runs that never sent a `run.end`. `RunSummary`: `{ "id", "runId", "routineKind", "routineName", "appVersion", "os", "startedAt", "endedAt", "outcome",
"durationMs", "eventCount", "warnCount", "errorCount", "truncated", "submitterName", "uploadedAt" }`. The page shows a
filterable list and, for one run, a timeline with level and source filters, highlighting long gaps (stalls).

## Downloads

Two products: **AutoPilot** (`autopilot`, described here) and **SeaQ Studio** (`seaqstudio`, Android only, with its own
allowed-accounts flag and its own update check; see [10_SEAQ_STUDIO_DOWNLOADS_API.md](10_SEAQ_STUDIO_DOWNLOADS_API.md)).
Each product has its own releases, folder and deletions, and its routes are the same with the product key in place of
`autopilot`, so a new app's downloads are added beside them. The rest of this section is AutoPilot's.

**Who may download:**

- **AutoPilot:** the admin, and accounts whose `canDownloadAutoPilot` is on
  ([03_ACCOUNTS_AND_MACHINES_API.md](03_ACCOUNTS_AND_MACHINES_API.md#accounts); off by default, the admin turns it on
  per account). Any other signed-in account gets `403 { "error": "Ask the admin to let this account download
  AutoPilot.", "code": "DOWNLOAD_NOT_ALLOWED" }` for the list and every file, and the website's Downloads page shows
  that sentence instead of the files.
- Checked against the account as stored now, never the token.

| Route | Who | Response |
| --- | --- | --- |
| `GET /api/downloads/autopilot` | the admin and allowed accounts (website cookie or app token) | `{ "latest": Release, "previous": [Release] }` (up to 2 previous) or `404` before the first release; `403 DOWNLOAD_NOT_ALLOWED` |
| `GET /api/downloads/autopilot/files/:version/:fileName` | the same | The file, `Content-Disposition: attachment`; `403 DOWNLOAD_NOT_ALLOWED` |
| `DELETE /api/admin/downloads/autopilot/:version` | the admin | `200 { "deletion": { "version": "1.1.0", "requestedAt": "…", "doneAt": null } }`; `404` when the manifest does not list the version; `409` when it is the only release left. Asking again answers the same record |

**Update checks:**

| Route | Who | Response `200` |
| --- | --- | --- |
| `GET /api/app/:platform` | public, no sign-in (so a signed-out AutoPilot can still learn about updates) | AutoPilot's: `{ "platform": "windows", "version": "1.1.0", "build": 170, "commit": "fadd6e3", "releasedAt": "…", "downloadUrl": "https://amc.naikio.in/downloads" }`, `Cache-Control: public, max-age=300` |

- `GET /api/app/:platform` takes `windows`, `macos`, `linux` or `android`. It answers `404` when AutoPilot's latest release has no file for that platform or nothing is
  published yet. They answer only these fields (never file paths or hashes). AutoPilot's update check answers every
  caller, also an account not allowed to download AutoPilot (it reveals only version and build); its `downloadUrl`
  still opens the Downloads page, which says what to do.
- The app compares the server's `build` with its own build number (the commit count): if the server's is higher it
  shows "Update available: <version> (<build>)". If the call fails, answers `404` or has no build number, it shows
  nothing. Builds before 1.23.0 offer an **Install** button that opens `downloadUrl`; later builds update themselves
  (below) and open `downloadUrl` only when they can't.

**In-app update** (owner decision, 5 December 2026), AutoPilot's namespace only
([07](07_AUTOPILOT_API_V1.md#routes)), signed in with an AutoPilot app session and allowed to download, as for the
Downloads page:

| Route (`/api/apps/autopilot/v1` +) | Response `200` |
| --- | --- |
| `GET /update/:platform/file` | `{ "platform": "windows", "version": "1.1.0", "build": 170, "kind": "msi", "fileName": "AutoPilot-1.1.170.msi", "bytes": 136314880, "sha256": "e6b8…" }`, `Cache-Control: private, no-store` |
| `GET /update/files/:version/:fileName` | The file, as `GET /api/downloads/autopilot/files/:version/:fileName` |

- `:platform` is `windows`, `macos`, `linux` or `android`. `404` when the latest release has no file for it or nothing
  is published; `401` signed out; `403 WRONG_APP` for another app's or a website token; `403 DOWNLOAD_NOT_ALLOWED` for
  an account the admin has not allowed. They answer only these fields, of the latest release's one file for the
  platform.
- **What the app does:**
    1. When the public check finds a newer build, it asks for the file and downloads it in the background (Settings
       switch "Download updates automatically", on by default; off, it waits for **Download**). It downloads only a
       build newer than its own, into its own updates folder, and keeps the file only when its size and SHA-256 match
       exactly; anything else is deleted and shown as a failed download.
    2. It never installs while a routine runs in any browser or a start is waiting: installing closes the app. **Install
       now** then waits and installs as soon as nothing runs. The switch "Install automatically when nothing runs" (off
       by default) installs a downloaded build without asking.
    3. Each platform installs its own way, then AutoPilot opens again:
        - **Windows:** `msiexec /i <file> /passive /norestart` after the app has quit; Windows asks for an
          administrator's approval because the MSI installs for all users. The app reopens from its Start menu
          shortcut.
        - **macOS:** mounts the DMG, replaces the running `AutoPilot.app` with the one inside, and opens it. (Releases
          include macOS only when it is published for macOS.)
        - **Linux:** installs the DEB with `apt-get install`, through `sudo -n` where the account may do so without a
          password, otherwise `pkexec`, which asks for the password.
        - **Android:** hands the APK to Android's installer, which asks "Update AutoPilot?" every time (an app outside
          the Play Store can't skip it). The first time, Android asks to allow installs from AutoPilot. The APK must be
          signed with the same key as the installed app.
    4. Signed out, refused or failing, it shows why in Settings → About and offers the Downloads page instead.
- The admin sees each computer's version in Machines (`appVersion`,
  [03](03_ACCOUNTS_AND_MACHINES_API.md#machines)).
- **Deleting a release** (admin, to free the server's disk; owner decision, 29 November 2026), per product: AMC
  records it and from that moment leaves the version out of every answer above for that product, its update check
  included. When the latest is
  deleted, the newest remaining release becomes `latest`, and a deleted release's files answer `404`. The response
  shapes do not change. Within a minute the server's prune job removes the version from `manifest.json` and deletes its
  folder. The last remaining release of a product cannot be deleted. A deleted version number stays hidden for good, so a release is
  never republished under it.

`Release`:

```json
{
    "version": "1.1.0",
    "build": 170,
    "commit": "fadd6e3",
    "releasedAt": "2026-11-28T12:00:00.000Z",
    "notes": ["Android click routines", "AMC Q&A sync"],
    "files": [
        { "platform": "windows", "kind": "msi", "fileName": "AutoPilot-1.1.170.msi", "bytes": 136314880, "sha256": "e6b8…", "minimumOs": "Windows 10 64-bit" },
        { "platform": "macos", "kind": "dmg", "fileName": "AutoPilot-1.1.170.dmg", "bytes": 0, "sha256": "…", "minimumOs": "macOS 13, Apple silicon" },
        { "platform": "linux", "kind": "deb", "fileName": "autopilot_1.1.170_amd64.deb", "bytes": 0, "sha256": "…", "minimumOs": "Debian 12 / Ubuntu 22.04, x86-64" },
        { "platform": "android", "kind": "apk", "fileName": "AutoPilot-1.1.0-170.apk", "bytes": 0, "sha256": "…", "minimumOs": "Android 8.0" }
    ]
}
```

- `sha256` is the full 64-character lowercase hex digest and `bytes` the real size; a manifest that breaks either rule
  makes the list answer `503`.
- `platform` is `windows`, `macos`, `linux`, `android` or `ios`; a platform without a file in a release is left out
  (AutoPilot has no iOS file).
- The website shows each product's latest release first with each file's size, SHA-256 and minimum system, and how to
  install it (Android: install over USB or allow the source, and for AutoPilot, Play Protect may block apps that use
  Accessibility services).

## Publishing a release

- **Where files live on the server:** one folder per product under `/srv/sites/amc/downloads/`: `autopilot/` and `seaqstudio/`,
  each with `<version>/` folders and one `manifest.json` (the shape of the `GET` response above). The
  app container mounts `/srv/sites/amc/downloads` read-only; the app never writes there (only the host prune
  job below does, for releases the admin deleted).
- **Who builds what:** the Mac builds the DMG and the Android APK; **Legion** builds
  the Windows MSI (never the home server, which only serves); a Linux VM (on Legion or the Mac, not the home server)
  builds the DEB. Every build comes from the release commit. Android APKs are signed with each app's own release key
  (`~/Projects/AndroidStudio/Keystore/<App>.jks`, password in the macOS Keychain).
- **How:** each product's publisher (AutoPilot's `./dev publish`, run by `./dev version patch|minor|major` after it
  tags and pushes) builds or fetches every installer, checks each SHA-256, copies
  the new version folder to `<product>/` on the server over SSH, then replaces `<product>/manifest.json` atomically
  (write a temporary file, then rename). It keeps only the newest version folder and deletes older ones, and the
  manifest lists no previous releases (owner decision, 30 November 2026: only the latest release of each product is
  offered). A platform
  that fails to build is reported and left out; the rest are still published.
- **Lock:** while it replaces `manifest.json` and deletes old version folders, the publisher holds
  `flock -w 60 /srv/sites/amc/downloads/<product>/.publish.lock` on the server. AMC's prune job
  (`scripts/server/downloads-prune.sh`, a systemd timer on the host, not the app container) handles each product in
  turn under the same per-product lock to remove deleted releases. On every run it removes every deleted version
  again, so a publish that read the manifest before a deletion and writes it back is corrected within a minute; AMC
  hides the version meanwhile.
