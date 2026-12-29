# Accounts and machines contract

> **Generated copy, do not edit.** The source is the AMC hub: `~/Projects/Agents/AmcHub/docs/shared/03_ACCOUNTS_AND_MACHINES_API.md`. Edit it there; `tools/sync_shared_docs.py` regenerates this file.

**Type:** reference · **Checked:** 2026-12-29

Owner: AMC (the server owns the contract; AutoPilot adapts to it).

## Overview

Only the admin creates AMC accounts. One account signs in to the website, AutoPilot and SeaQ Studio Audio, and may download
both apps. Each app works only on the computers and phones the admin has approved for it.

## Technical

AMC accounts are created only by the admin. Apps that sign in to AMC (AutoPilot, and other apps later) work
only on the machines the admin approved; the AMC website is independent of any app and signs in with email and
password from any browser. This replaces open
registration and changes sign-in in [01_QA_SYNC_API.md](01_QA_SYNC_API.md#signing-in).

On this page:

- [The admin](#the-admin)
- [Accounts](#accounts)
- [Machines](#machines)
- [Signing in from the app](#signing-in-from-the-app)
- [Opening AMC from the app (shortcut)](#opening-amc-from-the-app-shortcut)
- [Signing in on the website](#signing-in-on-the-website)
- [Admin routes (website and app)](#admin-routes-website-and-app)
- [Errors](#errors)

### The admin

- There is exactly **one admin**. It is created (or an existing account is made admin) only on the server with
  `npm run admin:create -- --email <email> --name "<name>"`, which refuses while another admin exists, asks for the
  password on the terminal (never as an argument) and prints nothing secret. No API route creates, promotes or demotes
  an admin. `npm run admin:create -- --replace` hands the role to another account and is the only way to change it.
- The admin's own machines are approved automatically when the admin signs in from the app (the admin is trusted).

### Accounts

- Open registration is removed: `POST /api/auth/register` answers `404`, and the website has no "Create account".
- The admin creates each account with a name, an email, a **machine limit** (the default the admin sets, 3 at first;
  at most 20) and a password (the admin's own, or one AMC makes up and shows once). **The account signs in with that
  password and is never made to change it** (owner decision, 29 December 2026,
  hub `docs/decisions/07_ACCOUNTS_USE_THE_PASSWORD_THE_ADMIN_GIVES.md`, superseding decision 03). It may change it
  itself later, on the website or in an app.
- An account is `active` or `disabled`. Disabling ends all its sessions and machine links at once.
- The admin can reset an account's password (a new one AMC makes up and shows once; the reset ends
  the account's sessions; the new password is the account's own) and change its machine limit.
- **Downloads:** every account may download both AutoPilot and SeaQ Studio Audio, and sign in to both apps (owner decision,
  24 December 2026, hub `docs/decisions/04_EVERY_ACCOUNT_DOWNLOADS_BOTH_APPS.md`). `canDownloadAutoPilot` and
  `canDownloadSeaqStudio` are no longer permissions: AMC always answers `true` for both, so that existing builds keep
  working. It still accepts and stores them on create and edit; the stored values only decide the account type shown.
- **AutoPilot reviewer** (`canReviewQa`, owner decision 1 December 2026): off by default; the admin turns it on for at
  most three accounts. A reviewer may review submissions and correct the Q&A database on the website, and nothing else
  of the admin's. What it controls: [06_QA_COPIES_AND_REVIEW_API.md](06_QA_COPIES_AND_REVIEW_API.md).
- **Account types** (owner decision, 1 December 2026): the admin creates an account by choosing its type, a preset of
  what AMC stores for it, grouped by the service it is for. AMC owns the list; the website shows
  it from `GET /api/admin/account-types`, so a new service's types need no change in either. For now:

    | `key` | Name | Stored AutoPilot mark | Stored SeaQ Studio Audio mark | `canReviewQa` |
    | --- | --- | --- | --- | --- |
    | `autopilot-user` | AutoPilot User | `true` | `false` | `false` |
    | `autopilot-reviewer` | AutoPilot Reviewer | `true` | `false` | `true` (at most three) |
    | `seaqstudio-user` | SeaQ Studio Audio User | `false` | `true` | `false` |

    The two marks allow nothing: an AutoPilot User and a SeaQ Studio Audio User differ in name alone. An account's
    `accountType` is the type whose stored marks and reviewer permission match it exactly, or `null` (the admin, or a
    mix no type has). Changing them later in edit changes the type shown.
- **First password:** when creating an account the admin may set it, usually with the password generator on the website
  (made on the device, at least 12 characters). Without one AMC makes one up and shows it once. Either way the account
  signs in with it.

### Machines

- **Machine ID:** AutoPilot computes `machineId` = lowercase hex SHA-256 of `"autopilot-machine-v1:" + <platform
  identifier>`: macOS `IOPlatformUUID`, Windows `HKLM\SOFTWARE\Microsoft\Cryptography\MachineGuid`, Linux
  `/etc/machine-id`, Android `Settings.Secure.ANDROID_ID`. Only the hash leaves the computer.
- **Machine record** (per account): `id`, `machineId`, `label` (the app's device name, for example `AutoPilot on
  MacBook`), `platform` (`windows`, `macos`, `linux`, `android`, `ios`), `status` (`pending`, `approved`, `revoked`),
  `firstSeenAt`, `lastSeenAt`, `approvedAt`. The same physical machine may appear under several accounts. The admin's
  machine list also has `appVersion`: the app version (`X-AutoPilot-App-Version`, for example
  `1.22.2+build.297.g6b7b851`) the machine's newest session last reported, or `null`.
- **One app per machine record** (owner decision, 23 December 2026): each record has `app` (`autopilot` or
  `seaqstudio`). SeaQ Studio Audio hashes its own identifier with the prefix `"seaqstudio-machine-v1:"`, so the same phone is
  a separate machine for each app and is approved separately
  ([11_SEAQ_STUDIO_SIGN_IN_AND_MODELS_API.md](11_SEAQ_STUDIO_SIGN_IN_AND_MODELS_API.md)). Existing records are
  AutoPilot's.
- **Limit:** an account may have at most its machine limit of `approved` machines, counted over both apps. Approving beyond it answers `409`;
  the admin raises the limit or revokes another machine first. Pending machines don't count.
- **Revoking** a machine ends that machine's app sessions for that account at once.

### Signing in from the app

`POST /api/auth/app/login` takes `{ "email", "password", "deviceName", "machineId", "platform", "client"? }`.

- `platform` is `windows`, `macos`, `linux`, `android` or `ios`.
- `client` names the app: `"autopilot"` (the default when absent; AutoPilot sends none). Any other value answers `400`;
  SeaQ Studio Audio signs in only through its own namespace ([11](11_SEAQ_STUDIO_SIGN_IN_AND_MODELS_API.md#signing-in)).
- Order of checks: the password (`401 { "error": "Invalid email or password" }`, the same for an unknown email whatever
  the `client`); a disabled account (`403 ACCOUNT_DISABLED`); then the machine as below. The admin's own new device is approved at once, as for
  AutoPilot.
- AutoPilot computes `machineId` with the prefix `"autopilot-machine-v1:"` and sends `X-AutoPilot-App-Version` on every
  request; AMC stores it with the session and updates it on each refresh.

- Approved machine: `200 AppSession` as before, plus `"machine": { "id", "status": "approved" }` and
  `"mustChangePassword": boolean`.
- Unknown machine: the server records it as `pending` and answers `403 { "error": "This computer is waiting for the
  admin's approval.", "code": "MACHINE_PENDING" }`. The app says so and offers **Try again**. A pending machine of the
  admin is approved straight away instead.
- Revoked machine: `403 { "code": "MACHINE_REVOKED" }`. Disabled account: `403 { "code": "ACCOUNT_DISABLED" }`.
- `mustChangePassword`: since decision 07 AMC never sets it, and it is `false` for every account; the apps keep
  handling it. When it is `true`, the session can only call `POST /api/auth/app/change-password`
  `{ "currentPassword", "newPassword" }` (at least 12 characters) and `logout` until the password is changed; anything
  else answers `403 { "code": "PASSWORD_CHANGE_REQUIRED" }`.
- `change-password` answers `204` with no body: the session in use carries on (the app refreshes its access token)
  and every other session of the account ends. A wrong current password, or a new one equal to the current one,
  answers `400 { "error" }` with a sentence the app shows as it is.
- Refresh tokens and app access tokens carry the machine; they stop working as soon as the machine is revoked or the
  account disabled.

### Opening AMC from the app (shortcut)

**Open AMC** in a signed-in app signs the computer's default browser in to the website without typing the password
again. It is a convenience only: the website does not need it.

1. The app calls `POST /api/auth/app/browser-link` and gets `{ "url": "https://amc.naikio.in/link#<token>",
   "expiresIn": 60 }`. The token is random (at least 32 bytes), stored only as a SHA-256 hash, valid for 60 seconds
   and usable once.
2. The app opens that URL; the token is in the URL **fragment**, so it never reaches server logs or `Referer`
   headers. The page calls `POST /api/auth/browser-link/redeem` `{ "token" }`.
3. The server marks the token used (`UPDATE … SET used_at … RETURNING`) and answers with the ordinary website session
   cookie (`amc_token`). A used, expired or unknown token answers `400 { "error": "This link has expired. Open
   AMC from the AutoPilot app again." }`.

### Signing in on the website

- `POST /api/auth/login` takes `{ "email", "password" }` from any browser. An unknown email and a wrong password both
  answer `401 { "error": "Invalid email or password" }`; a disabled account answers `403 { "code":
  "ACCOUNT_DISABLED" }` only after a correct password. No machine or app is involved.
- An account flagged `mustChangePassword` (none since decision 07) must change it first, on the website
  (`POST /api/auth/change-password`) or in the app. Until then other requests answer `403 PASSWORD_CHANGE_REQUIRED`.
- Forgotten password: the email-code reset works from any browser and never reveals whether an account exists.
- Each sign-in on the website (password, the one-time link, or the new session after a password change) starts a
  **website session** for that browser, held in the `amc_token` cookie (`HttpOnly`, `SameSite=Lax`, `Secure` in
  production). Like a Google account on a device (owner decision, 29 November 2026), a website session has no absolute
  limit: it stays signed in while the browser is used and ends after 180 days without use. AMC renews it on use (at
  most every 10 minutes) by answering with a fresh `amc_token` cookie for the same session; only the cookie is
  renewed, never a Bearer token.
- Website sessions end when that browser signs out, when it is signed out from Settings → Signed-in browsers, when the
  account is disabled, when the admin resets its password, or when the account holder changes or resets the password
  (all website sessions, including after a password change in the app). Approving or revoking a machine affects app
  sessions only.
- Settings → Signed-in browsers (the account's own sessions only, website sessions only; an app token answers `403`):
    - `GET /api/auth/sessions` answers `{ "sessions": [{ "id", "label", "signedInAt", "lastUsedAt", "current" }] }`,
      the most recently used first; `label` is the browser and system (for example "Chrome on macOS"); the full
      browser string and the IP address are never stored.
    - `DELETE /api/auth/sessions/{id}` answers `204`, or `404` when it is not one of the account's live sessions;
      signing out the current browser also clears its cookie.
    - `DELETE /api/auth/sessions/others` answers `{ "signedOut": <count> }` and keeps the current browser signed in.

### Admin routes (website and app)

All under `/api/admin`, admin only (role read from the database), from the website or an approved app session.
Responses never include password hashes or tokens.

| Route | Purpose |
| --- | --- |
| `GET /api/admin/accounts?status=&q=&page=&pageSize=` | `{ "accounts": [Account], "page", "pageSize", "total" }` |
| `GET /api/admin/accounts/:id` | `{ "account": Account }` (the same `Account` as a list item); `404` when unknown |
| `GET /api/admin/account-types` | `{ "accountTypes": [{ "key", "name", "service", "description", "canDownloadAutoPilot", "canDownloadSeaqStudio", "canReviewQa", "available" }] }`; `available` is `false` while the type cannot go to one more account (all reviewer places taken) |
| `POST /api/admin/accounts` | `{ "name", "email", "machineLimit", "accountType"?, "password"?, "canDownloadAutoPilot"?, "canDownloadSeaqStudio"?, "canReviewQa"? }` → `201 { "account": Account, "temporaryPassword"? }`. `accountType` sets these three and is never sent with them (`400`); without it all default `false`. The two `canDownload…` fields change no access. `password` (12 to 1,024 characters) is the first password; without it AMC makes one up and returns it once as `temporaryPassword`. A fourth reviewer is `409 REVIEWER_LIMIT_REACHED` |
| `PATCH /api/admin/accounts/:id` | `{ "name"?, "machineLimit"?, "status"?, "canDownloadAutoPilot"?, "canDownloadSeaqStudio"?, "canReviewQa"? }` (at least one; a fourth reviewer is `409 REVIEWER_LIMIT_REACHED`) → `{ "account": Account }` |
| `POST /api/admin/accounts/:id/reset-password` | `{ "temporaryPassword" }` (shown once; ends the account's sessions) |
| `GET /api/admin/machines?status=pending&app=&page=&pageSize=` | `{ "machines": [Machine & { "account": { "id", "name", "email" } }], "page", "pageSize", "total" }`; `app` (`autopilot` or `seaqstudio`) filters by app |
| `POST /api/admin/machines/:id/approve` | `{ "machine": Machine }`; `409` beyond the account's limit |
| `POST /api/admin/machines/:id/revoke` | `{ "machine": Machine }` |

- `pageSize` for both lists defaults to 20 and is at most 50.
- Creating an account with an email that already exists answers `409`; so do disabling the admin account and lowering
  a machine limit below the account's approved machines.
- A revoked machine can be approved again (subject to the limit).

`Account`: `{ "id", "name", "email", "role", "status", "machineLimit", "approvedMachines", "pendingMachines",
"mustChangePassword", "canDownloadAutoPilot", "canDownloadSeaqStudio", "canReviewQa", "accountType", "createdAt", "lastSignInAt" }`
(`canDownloadAutoPilot` and `canDownloadSeaqStudio` are always `true`; `canReviewQa` is always `true` for the admin; `accountType` is a type's `key` or `null`;
older clients ignore `canDownloadSeaqStudio`, `canReviewQa` and `accountType`). `Machine`: the record above, with
`app` (older clients ignore it). SeaQ Studio Audio's sessions and voice models have their own admin routes in
[11](11_SEAQ_STUDIO_SIGN_IN_AND_MODELS_API.md#admin-routes).

### Errors

As in the Q&A contract: `{ "error": "<sentence>", "code"?: "<CODE>" }`, rate limits on sign-in, password changes,
browser links and admin writes, and no account enumeration (sign-in answers the same for an unknown email as for a
wrong password, before any machine check reveals anything). Codes: `ACCOUNT_DISABLED`, `MACHINE_PENDING`,
`MACHINE_REVOKED`, `MACHINE_LIMIT_REACHED` and `PASSWORD_CHANGE_REQUIRED`.
