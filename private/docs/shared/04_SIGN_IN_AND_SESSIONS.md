# Sign-in and sessions

> **Generated copy, do not edit.** The source is the Cosmos–AutoPilot hub: `~/Projects/Agents/CosmosAutoPilotHub/docs/shared/04_SIGN_IN_AND_SESSIONS.md`. Edit it there; `tools/sync_shared_docs.py` regenerates this file.

Last checked: 1 December 2026, against the Cosmos backend and website and the AutoPilot app (sources are named in
Part 2). Owner: Cosmos (the server owns sign-in; AutoPilot adapts to it).

How every person signs in to Cosmos and out again, on every kind of computer and phone, and what happens behind the
scenes. **Part 1** is for the owner and the people who use Cosmos and AutoPilot: no code. **Part 2** is the technical
detail, with the source of every rule. The API contract itself stays in
[03_ACCOUNTS_AND_MACHINES_API.md](03_ACCOUNTS_AND_MACHINES_API.md) and
[01_QA_SYNC_API.md](01_QA_SYNC_API.md#signing-in); this page explains it end to end and does not change it.

On this page:

- [Part 1: general](#part-1-general)
    - [Who signs in](#who-signs-in)
    - [Where you can sign in](#where-you-can-sign-in)
    - [The Cosmos website](#the-cosmos-website)
    - [The AutoPilot app on a computer or phone](#the-autopilot-app-on-a-computer-or-phone)
    - [Open Cosmos from the app](#open-cosmos-from-the-app)
    - [Android and iPhone](#android-and-iphone)
    - [What the admin can do](#what-the-admin-can-do)
    - [What signs you out](#what-signs-you-out)
    - [Offline, updates, reinstalls and new computers](#offline-updates-reinstalls-and-new-computers)
    - [Common messages and what to do](#common-messages-and-what-to-do)
- [Part 2: technical](#part-2-technical)
    - [Two kinds of session](#two-kinds-of-session)
    - [Website sessions](#website-sessions)
    - [App sessions](#app-sessions)
    - [Inside the app: tokens, refresh and storage](#inside-the-app-tokens-refresh-and-storage)
    - [The one-time browser link](#the-one-time-browser-link)
    - [Passwords, temporary passwords and reset codes](#passwords-temporary-passwords-and-reset-codes)
    - [The admin bootstrap script](#the-admin-bootstrap-script)
    - [Logging and audit lines](#logging-and-audit-lines)
    - [Rate limits](#rate-limits)
    - [Database tables and cleanup jobs](#database-tables-and-cleanup-jobs)
    - [End-to-end sequences](#end-to-end-sequences)
    - [Limits and timings](#limits-and-timings)
    - [Error codes](#error-codes)
- [Found while writing](#found-while-writing)

## Part 1: general

### Who signs in

Nobody can create their own Cosmos account: there is no "Create account" anywhere.

| Who | How the account is made | What it can do |
| --- | --- | --- |
| **The admin** (exactly one) | Only on the server, with a script the owner runs (`npm run admin:create`). The password is typed on the server's terminal | Everything an account can do, plus the admin pages: Accounts, Machines, Q&A database, Q&A review, Diagnostics, Analytics. The admin's own computers are approved automatically when the admin signs in from AutoPilot |
| **Accounts the admin creates** | The admin enters a name, an email and a machine limit (how many computers may use AutoPilot with it; 1 unless the admin chooses up to 20). Cosmos shows a temporary password once | Sign in to the website from any browser; use AutoPilot's Cosmos sync on the computers the admin approved; see the dashboard, Downloads and Settings (profile, change password, signed-in browsers) |
| **The live-test account** | An ordinary account the admin creates for the owner's automatic check of the live site (`npm run live-test -- --auth`), with a machine limit of 1 | The same as any ordinary account, used only by the test, acting as AutoPilot on one fixed test computer (shown as "Cosmos live test", platform Linux). It is never the admin: the test refuses an admin account |

### Where you can sign in

| Where | What you sign in with | Needs the admin's approval of the computer? |
| --- | --- | --- |
| The **Cosmos website**, `https://cosmos.naikio.in`, in any browser: Mac, Windows or Linux computer, Android phone, iPhone or iPad | Email and password | No. The website works from any browser |
| The **AutoPilot app** on macOS, Windows, Linux, Android or iPhone: its first screen, required before anything else | Email and password | Yes. Each computer or phone is approved once per account |
| **Open Cosmos** in a signed-in AutoPilot app | Nothing more: the app signs your default browser in for you | The app itself must already be signed in on an approved computer |

The website and the app are signed in **separately**. Signing in to one does not sign in the other (except Open
Cosmos, which signs in the browser on purpose), and signing out of one does not sign out the other.

### The Cosmos website

#### Signing in

1. Open `https://cosmos.naikio.in`. Signed out, every page leads to **Sign in to Cosmos**.
2. Enter the email address and password, then choose **Sign in**.
3. The dashboard opens. That browser now has its own **website session**: it stays signed in (see below).

The same works on a phone; below 1024 pixels wide the pages move into a menu button. A wrong email and a wrong
password give the same message, so the page never reveals which emails have accounts.

```text
 Email + password ──> Cosmos checks the password ──> account disabled? ──yes──> "This account is disabled…"
                               │ wrong                    │ no
                               ▼                          ▼
              "Invalid email or password"     new website session for this browser
                                                          │
                                          temporary password? ──yes──> "Set your own password" screen
                                                          │ no
                                                          ▼
                                                      Dashboard
```

#### First sign-in with a temporary password

**Since 1 December 2026 (owner decision) the password the admin gives is the account's own**: a new account, or one
whose password the admin reset, signs in with it on the website and in AutoPilot and is never asked to change it. It
can be changed later in Settings. What follows applies only to an account still flagged from before (`mustChangePassword`).
After signing in with such a password the website shows only **Set your own password**: enter the temporary password as the current one and a new password
of at least 12 characters twice. Nothing else opens until it is done (**Sign out** is still offered). Choosing the new
password signs out every other browser and every AutoPilot app of the account; this browser stays signed in with a
fresh session. The temporary password can also be replaced in the AutoPilot app instead (see below).

#### Staying signed in

- Like a Google account on a device: a browser that is used **stays signed in**, with no fixed end date.
- Each use renews it, at most once every 10 minutes. A browser that is not used for **180 days** is signed out.
- Each browser (and each browser profile) has its own session. Private or incognito windows forget it when closed,
  and clearing the browser's cookies signs that browser out.

#### Signing out

- **Account menu → Sign out** signs out this browser only. Other browsers and the AutoPilot app stay signed in.
- **Settings → Signed-in browsers** lists every browser signed in to the account, with its browser and system (for
  example "Chrome on macOS" or "Safari on iOS"), when it signed in and when it was last used, and **This browser** on
  the current one. **Sign out** on a row signs that browser out; **Sign out all other browsers** keeps only this one.
  The admin sees only their own browsers here, never another account's.
- Cosmos itself removes the sign-in cookie when you sign out. If Cosmos cannot be reached at that moment, the page
  still shows you signed out, but the browser keeps its session until it next reaches Cosmos: sign out again then, or
  sign that browser out from Signed-in browsers in another one.

#### Forgotten password

1. On the sign-in page choose **Forgot password?** and enter the account's email; choose **Send OTP**.
2. Cosmos emails a **6-digit code**, valid for **5 minutes**. The page always says the same thing ("If the email
   exists, we've sent a one-time passcode."), so it never reveals whether an account exists. A disabled account gets
   no code.
3. Enter the code and a new password (at least 12 characters), then choose **Reset password**.
4. Sign in with the new password. A reset signs out **every** browser and every AutoPilot app of the account.

Each code works once; after 5 wrong tries, or after 5 minutes, request a new one. Requesting a new code replaces the
previous one. If Cosmos restarts in between, the code is forgotten and a new one is needed.

#### Changing your password

From the account menu (**Change password**) or **Settings → Change password**: the current password, then the new one
twice (at least 12 characters, different from the current one). Every other browser and every AutoPilot app of the
account is signed out; this browser carries on with a new session.

### The AutoPilot app on a computer or phone

AutoPilot needs a Cosmos account (owner decision, 1 December 2026): Cosmos holds the Q&A that every app uses, so the
app opens on the Cosmos sign-in and shows nothing else until it is signed in, on Mac, Windows, Linux and Android
alike. Once signed in it works offline (see [Staying signed in](#staying-signed-in)). Before 1 December 2026 sign-in
was optional, under Settings.

#### Signing in

1. Open AutoPilot. Without a sign-in it shows only the **Sign in to Cosmos** screen.
2. Enter the Cosmos email and password; choose **Sign in**.
3. If this computer is approved for the account, the app opens. **Settings → Cosmos sync** shows **Signed in to
   Cosmos as <name>**, with **Sync now**, **Open Cosmos** and **Sign out**, and the first sync starts. The admin also
   sees **Accounts** and **Machines**.
4. On a computer, the first sign-in also downloads the Q&A databases at once (no question asked), with progress,
   **Cancel** and **Continue**. Android has no course routines yet, so nothing is downloaded there.

The password is sent once and never kept. Only an anonymous ID for the computer (a one-way hash) goes with it.

#### Waiting for the admin's approval

The first sign-in from a new computer (each account counts its own computers) records the computer as **waiting**:

- The sign-in screen says "This computer is waiting for the admin's approval. Ask the admin to approve it, then
  choose Try again." The password stays in its field (on screen only) and the button becomes **Try again**. The app
  stays on this screen and nothing is synced.
- The admin sees the computer on the **Machines** page (website or app), waiting computers first, labelled with the
  account and, for example, "AutoPilot on macOS".
- Once approved, **Try again** signs in at once. The app does not keep asking by itself.
- An account may have at most its **machine limit** of approved computers. Waiting computers do not count. Beyond the
  limit the admin is told to raise the limit or revoke another computer first.
- The admin's own computers skip the wait.

```text
 AutoPilot: email + password + computer ID
        │
        ▼
  password right? ──no──> "That email and password don't match a Cosmos account."
        │ yes
  account disabled? ──yes──> "This Cosmos account is disabled. Ask the admin to enable it."
        │ no
  computer known for this account?
        ├── new ──────> recorded as waiting ──> "…waiting for the admin's approval…"  [Try again]
        ├── waiting ──> (the admin's own: approved at once) otherwise the same message
        ├── revoked ──> "The admin removed this computer from your account…"
        └── approved ─> signed in; temporary password? ──yes──> "Choose a new Cosmos password"
                                     │ no
                                     ▼
                              sync starts
```

#### Temporary password in the app

The password the admin gives is used as given (see above). Only for an account still flagged from before 1 December
2026, after signing in the sign-in screen shows **Choose a new Cosmos password**: the current (temporary)
password and a new one of at least 12 characters. Nothing syncs until it is changed. Changing it signs out every
browser and every other app of the account; this app stays signed in. The app offers this form only while a new
password is required; to change a password at any other time, use the website.

#### Staying signed in

- The app keeps its sign-in in the computer's own secure storage (the macOS Keychain, Windows' protected storage for
  your Windows user, or the Linux keyring), so it stays signed in across restarts and updates.
- Starting without a connection is fine: the app opens with the answers already on the computer and syncs when
  Cosmos can be reached.
- Each time it syncs it renews the sign-in. If AutoPilot does not reach Cosmos for **30 days**, or **90 days** after
  the sign-in in any case, or the admin revokes the computer or disables the account, the app goes back to the sign-in
  screen with "Your Cosmos session ended. Sign in again." The routines, history and answers on the computer are kept.
  Signing in again on an approved computer is immediate.

#### Signing out

**Settings → Cosmos sync → Sign out** removes the sign-in from this computer at once and tells Cosmos when it can be
reached, and the app returns to the sign-in screen. Nothing else is touched: the routine files, learned answers and
run logs stay on the computer, and the website stays signed in.

### Open Cosmos from the app

In a signed-in app (on an approved computer, after any temporary password was changed), **Open Cosmos** opens the
computer's default browser already signed in to the website, without typing the password.

- The link works **once** and for **one minute**. If the browser shows "This link has expired. Open Cosmos from the
  AutoPilot app again.", choose Open Cosmos again or sign in with email and password.
- It only starts an ordinary website session for that browser. From then on that browser behaves exactly as if you
  had typed the password (it appears under Signed-in browsers, and signing out of the app does not sign it out).

### Android and iPhone

- **The website** works in any phone browser, exactly as on a computer.
- **The AutoPilot app on Android and iPhone** signs in exactly as on a computer, as its first screen, through
  AutoPilot's namespace, and only AutoPilot User and AutoPilot Reviewer accounts use it (the admin is sent to the
  Cosmos app). Each phone is a machine, approved by the admin and counted towards the account's machine limit. Phones
  show SMY progress and, for reviewers, Q&A review; Android also runs routines. Phones download no Q&A databases.
- **Several accounts on a phone** (owner decision, 1 December 2026): the phone app may keep one session for each of
  several accounts and switch between them without the password (**Account → Add account**). Each is an ordinary app
  session of its own account: the phone enrols as a separate machine for each account (machines are per account and
  machine ID), so the admin approves it once per account, and ending one session (sign-out, password reset, revoked
  machine, disabled account) touches no other. Signing out ends only the signed-in account's session. Desktop apps
  keep one account. Cosmos needs nothing extra for this.

### What the admin can do

On the website's **Accounts** and **Machines** pages, or in the app under **Settings → Accounts** and **Settings →
Machines**:

| Action | Effect on signing in |
| --- | --- |
| **Create an account** (name, email, machine limit 1 to 20, account type) | The admin sets the password (with the generator) or Cosmos makes one up and shows it once, with **Copy**. Give it to the person privately; they sign in with it as given |
| **Reset a password** | A new password, shown once and used as given. Every browser and every app of the account is signed out |
| **Disable** an account | Every browser and every app of the account is signed out at once, and it can no longer sign in anywhere. The admin's own account cannot be disabled |
| **Enable** it again | It can sign in again (nothing that was signed out comes back) |
| **Change the machine limit** | It cannot go below the account's approved computers |
| **Approve** a waiting (or revoked) computer | That account can sign in to AutoPilot on it; refused beyond the machine limit |
| **Revoke** a computer | AutoPilot on that computer is signed out of that account at once. The website is not affected, even a browser opened from that computer with Open Cosmos |
| **Settings → Signed-in browsers** | The admin's own browsers only, like any account |

The admin cannot see or end another account's website sessions one by one; disabling the account or resetting its
password ends them all. Every admin action is written to the server's log as an audit line (never a password).

### What signs you out

| Event | AutoPilot apps of the account | Browsers of the account |
| --- | --- | --- |
| Sign out in the app | That app | Kept |
| Sign out on the website | Kept | That browser |
| Signed out from Settings → Signed-in browsers | Kept | That browser, or all other browsers |
| Own password change on the website | All | All; this browser gets a new session |
| Own password change in the app | All others; this app carries on | All |
| Password reset with an email code | All | All |
| Admin resets the password | All | All |
| Admin disables the account | All | All |
| Admin revokes a computer | That computer's app | Kept |
| 180 days without using that browser | Kept | That browser |
| 30 days without the app reaching Cosmos, or 90 days after the app signed in | That app | Kept |
| Clearing the browser's cookies, or closing a private window | Kept | That browser |

### Offline, updates, reinstalls and new computers

- **Offline, app:** routines run and use the answers already on the computer. The sign-in is kept; syncs try again
  later (after 1, 5 and 15 minutes, then every hour) and on **Sync now**. Signing in needs a connection. Signing out
  offline removes the sign-in from the computer; Cosmos ends that session by itself after 30 days unused.
- **Offline, website:** the website needs Cosmos; pages show a connection error. The sign-in itself is not lost.
- **App update:** the sign-in and the computer's approval stay: the secure storage is outside the app, and the
  computer ID comes from the operating system, not from AutoPilot.
- **App reinstall:** the same, unless the secure-storage item was removed (on Windows it is a file in
  `~/.autopilot/secure/`); then sign in again, on the same approved computer.
- **Operating system reinstalled, or a new computer:** the computer ID may be different, so Cosmos sees a new
  computer that waits for approval and counts against the machine limit once approved. The admin can revoke the old
  one to make room.
- **Several accounts on one computer:** each account has its own approval for that computer.
- **Website on a new browser or phone:** just sign in; no approval is involved.

### Common messages and what to do

| Where | Message | What to do |
| --- | --- | --- |
| Website | Invalid email or password | Check both; use **Forgot password?** if needed |
| Website | This account is disabled. Ask the admin. | Ask the admin to enable it |
| Website | Too many attempts. Wait a few minutes and try again. | Wait 15 minutes |
| Website | This link has expired. Open Cosmos from the AutoPilot app again. | Use Open Cosmos again (once, within a minute), or sign in |
| Website | OTP expired. Request a new code. / Too many attempts. Request a new code. / OTP not found. Request a new code. | Request a new code |
| Website | Invalid OTP. Try again. | Check the 6 digits from the latest email |
| Website | The current password is not correct. / Choose a password different from the current one. | Re-enter the current password, or pick a new one |
| Website | Signed out unexpectedly (back at the sign-in page) | The session ended (see the table above): sign in again |
| App | That email and password don't match a Cosmos account. Check them and try again. | Check both; reset the password on the website if needed |
| App | This computer is waiting for the admin's approval. Ask the admin to approve it, then choose Try again. | Ask the admin, then **Try again** |
| App | The admin removed this computer from your account. Ask the admin to approve it again. | Ask the admin |
| App | This Cosmos account is disabled. Ask the admin to enable it. | Ask the admin |
| App | Your Cosmos session ended. Sign in again to keep syncing. | Sign in again; if the computer was revoked or the account disabled, the sign-in says so |
| App | Too many sign-in attempts. Wait a few minutes, then try again. | Wait 15 minutes |
| App | Couldn't reach Cosmos. Check your internet connection and try again. | Check the connection |
| App | AutoPilot couldn't save your session securely, so you weren't signed in. Check that your system keychain is unlocked. | Unlock the keychain or keyring and sign in again |
| App | Not available on this computer. Sync needs the system's secure storage to keep your session safe. | On Linux, install the Secret Service tool (`secret-tool`) and restart AutoPilot |
| App | AutoPilot couldn't identify this computer, so Cosmos can't approve it. Restart AutoPilot and try again. | Restart AutoPilot; on Linux check that `/etc/machine-id` exists |
| App | That current password isn't right. Enter the temporary password you signed in with. | Enter the temporary password exactly |
| App | Couldn't open your web browser. Check that a default browser is set, then try again. | Set a default browser |

## Part 2: technical

Sources are named as `path:symbol`. Cosmos paths are relative to its repository (`backend/…`, `frontend/…`);
AutoPilot paths to its repository (`feature/…`, `shared/…`, `core/…`).

### Two kinds of session

| | Website session | App session |
| --- | --- | --- |
| Who uses it | Any browser on the Cosmos website | AutoPilot desktop |
| Started by | `POST /api/auth/login`, `POST /api/auth/browser-link/redeem`, the new session after `POST /api/auth/change-password` | `POST /api/auth/app/login` |
| Row | `website_sessions` (one per browser) | `app_sessions` (one per sign-in) and `app_refresh_tokens` |
| Carried in | `cosmos_token` cookie (`HttpOnly`), a JWT naming the row | `Authorization: Bearer <access JWT>`, plus a refresh token in the body of refresh and logout |
| Tied to a computer | No | Yes: `app_sessions.machine_id`, which must be `approved` |
| Lifetime | 180 days idle, no absolute limit | Access token 15 minutes; refresh token 30 days unused; session 90 days |
| Renewal | Server renews the cookie on use, at most every 10 minutes | App rotates the refresh token |

Both use Cosmos's own HS256 JWT signed with `JWT_SECRET` (`backend/utils/jwt.ts:signJwt`, `verifyJwt`; only `HS256` is
accepted, the signature is compared in constant time and `exp` is enforced). A Bearer header wins over the cookie;
only a cookie is ever renewed (`backend/middleware/authenticate.ts:readToken`).

### Website sessions

#### Sign-in

`backend/controllers/authController.ts:login` → `passwordSignIn`:

1. `email` and `password` are required (`400 "email and password are required"`).
2. `checkCredentials`: the account is found by lowercased email (`backend/services/userService.ts:fetchUserByEmail`);
   the password is checked with PBKDF2. An unknown email is checked against `DUMMY_PASSWORD_HASH`, so it takes as
   long and answers the same `401 "Invalid email or password"`.
3. Only after a correct password: a `disabled` account answers `403 ACCOUNT_DISABLED`.
4. `recordSignIn` sets `user_account.last_sign_in_at`; the usage counter `website_sign_in` is counted.
5. `backend/services/websiteSessionService.ts:createWebsiteSession` inserts the row and signs the token;
   `setWebsiteSessionCookie` sets the cookie. The answer is `{ user, token }`.

No machine, app or machine cookie is involved. A machine cookie from before 28 November 2026 is cleared on every
`/api/auth` answer (`authenticate.ts:clearRetiredMachineCookie`).

#### The cookie and its token

- **Cookie:** `cosmos_token`, `HttpOnly`, `SameSite=Lax`, `Secure` when `COOKIE_SECURE` (default: on in production),
  path `/`, `Max-Age` 180 days (`websiteSessionService.ts:cookieFlags`, `setWebsiteSessionCookie`).
- **JWT claims:** `sub` (account id), `name`, `role`, `email`, `sv` (the account's `session_version`), `wsid` (the
  `website_sessions.id`, `ws_` + 32 hex), `wsk` (the session key: 32 random bytes as 64 hex, stored only as its
  SHA-256 in `token_hash`), `iat`, `exp` (180 days). No `sid`.
- **Label:** `backend/utils/userAgent.ts:browserLabel` turns the `User-Agent` (first 512 characters) into "Chrome on
  macOS", "Safari on iOS", "Browser on Linux" or "Unknown browser". Only the label is stored.

#### Checking every request

`authenticate.ts:createAuthenticate` → `resolveAccess` → `websiteSessionService.ts:websiteAccess`. A website token
(no `sid`) is accepted only when:

- `sv` is a number, and `wsid` and `wsk` are strings;
- the row exists with the same `user_id`, `token_hash = sha256(wsk)`, `revoked_at IS NULL` and `expires_at > now`;
- the account is `active` and its `session_version` equals the token's `sv`.

Otherwise `401 "Invalid or expired token"` (no token: `401 "Authorization required"`). While
`must_change_password` is set, only `GET /api/auth/me` and `POST /api/auth/change-password` pass
(`authenticateForPasswordChange`); everything else answers `403 PASSWORD_CHANGE_REQUIRED`. Admin routes then read the
role from the database, not the token (`backend/middleware/requireRole.ts`), so a demoted admin loses access at once.

#### Renewal

`authenticate.ts:renewWebsiteSession`, after the checks above and before the handler:

- only for a token that came in the **cookie**, names a row (`wsid`), and whose row's `last_used_at` is at least
  `WEBSITE_SESSION_RENEW_AFTER_SECONDS` (10 minutes) old;
- `touchWebsiteSession` sets `last_used_at = now`, `expires_at = now + 180 days` (only if still live);
- `reissueWebsiteToken` signs the same claims (`sub`, `name`, `role`, `email`, `sv`, `wsid`, `wsk`) with a new `exp`,
  and the response carries the new cookie.

Never renewed: a Bearer token, a token without `wsid`, sign-out (it runs no authentication), a request the CORS check
refuses, and a request refused for `PASSWORD_CHANGE_REQUIRED`. A response sets `cosmos_token` at most once: a later
cookie in the same response (a new session after a password change, or the clearing cookie) replaces the renewal
(`websiteSessionService.ts:dropSessionCookie`).

#### How a website session ends

| Path | Code | What happens |
| --- | --- | --- |
| Sign out | `authController.ts:logout` | Clears the cookie first, then `revokeWebsiteSessionByKey(wsid, wsk)`; an expired or unreadable cookie is just cleared |
| Signed-in browsers, one | `revokeSession` → `revokeOwnWebsiteSession` | Only the account's own live row; `404` otherwise; the current one also clears the cookie |
| Signed-in browsers, others | `revokeOtherSessions` → `revokeWebsiteSessions(…, { exceptSessionId })` | Answers `{ signedOut: n }` |
| Password change, reset, disable, admin:create on an existing account | `backend/services/accountService.ts:endAccountAccess` | Revokes every row and raises `session_version` by one |
| Idle | `expires_at` | 180 days after the last renewal |

**`session_version`** (`user_account.session_version`) is a counter in every website token (`sv`). Raising it makes
every existing website token fail the check at once, including tokens from before `website_sessions` existed, which
have no row to revoke.

#### Origin, CORS and CSRF

- `backend/middleware/security.ts:corsPolicy`: a request whose `Origin` is not in the allowlist (`CORS_ALLOWED_ORIGINS`)
  answers `403 "This origin is not allowed."` before any route; requests without an `Origin` header pass.
  Credentials are allowed only for listed origins.
- The cookie is `SameSite=Lax`, so other sites' requests do not carry it on `POST`, `PUT`, `PATCH` or `DELETE`.
- There is no separate CSRF token; the origin allowlist and `SameSite` are the protection. Helmet sets the Content
  Security Policy (`frame-ancestors 'none'`, `form-action 'self'`), and every `/api` answer is `Cache-Control:
  no-store` (`preventApiCaching`).

#### Older tokens

- A token with `sv` but no `wsid` (the one-hour tokens from before website sessions) is accepted until its own `exp`,
  checked only against the account and `session_version`, and never renewed.
- `POST /api/auth/mobile/login` (no current client) creates a website session and returns its token in the body;
  used as a Bearer token it works until its `exp` and is never renewed.
- A token with the retired guest role answers `401 "Guest sessions are no longer supported"`.

#### Signed-in browsers

`GET /api/auth/sessions` (`listWebsiteSessions`, live rows only, most recently used first, at most
`WEBSITE_SESSION_LIST_LIMIT` = 100), `DELETE /api/auth/sessions/:id` (`:id` must match `ws_` + 32 hex,
`websiteSessionParams`), `DELETE /api/auth/sessions/others`. An app token or a token without `wsid` answers `403
"Manage signed-in browsers on the Cosmos website."` (`currentWebsiteSession`). Each entry is exactly `{ id, label,
signedInAt, lastUsedAt, current }` (`serializeWebsiteSession`). Website:
`frontend/src/components/account/SignedInBrowsers.tsx`.

#### The website's side

- `frontend/src/services/axios.ts`: every request sends the cookie (`withCredentials`); any `401` on a request not
  marked `skipAuth` sends the browser to `/login`. Sign-in, `/me`, the link, reset and sign-out are `skipAuth`.
- `frontend/src/context/AuthContext.tsx`: at start `GET /api/auth/me` decides signed in or out; `signOut` calls
  `POST /api/auth/logout` and shows the signed-out state even if the call fails.
- `frontend/src/pages/ChangePassword.tsx` replaces every page while `must_change_password` is set.

### App sessions

#### Sign-in request

`POST /api/auth/app/login`, validated by `backend/validation/schemas.ts:appLoginBody` (strict: unknown fields are
refused):

| Field | Rule | Sent by AutoPilot as |
| --- | --- | --- |
| `email` | 1 to 254 characters, trimmed | The typed email, trimmed (`CosmosSyncEngine.signIn`) |
| `password` | 1 to 1,024 characters | The typed password; never stored |
| `deviceName` | 1 to 60 characters | `AutoPilot on macOS`, `AutoPilot on Windows` or `AutoPilot on Linux`: the operating system, deliberately not the computer's name (`shared/src/jvmMain/…/CosmosSyncFactory.jvm.kt:desktopName`) |
| `machineId` | 64 lowercase hex | `MachineIdentity.hash` (below) |
| `platform` | `windows`, `macos`, `linux`, `android` | From the operating system name |

Every request also carries `X-AutoPilot-App-Version`, stored as `app_sessions.app_version` at sign-in and updated on
each refresh (`backend/utils/appVersion.ts:appVersionOf`).

#### Order of checks

`backend/controllers/appAuthController.ts:appLogin`:

1. Password (same timing and the same `401 "Invalid email or password"` for an unknown email).
2. `disabled` → `403 ACCOUNT_DISABLED` (no computer is recorded).
3. `backend/services/machineService.ts:enrolMachine`: `INSERT … ON CONFLICT (user_id, machine_id) DO UPDATE` refreshes
   `last_seen_at`, `label` and `platform`; a new row is `pending`. A `pending` row of the admin is approved at once
   (beyond the limit). A `revoked` row of the admin stays revoked.
4. `pending` → `403 MACHINE_PENDING`; any other non-approved status → `403 MACHINE_REVOKED`.
5. `backend/services/appSessionService.ts:createAppSession` (one transaction): an `app_sessions` row (`as_` + 32 hex,
   `machine_id`, `device_name`, `app_version`, `expires_at = now + 90 days`) and its first refresh token.
6. `recordSignIn`; usage counter `app_sign_in` with the platform.
7. Answer (`serializeAppSession`): `accessToken`, `accessTokenExpiresIn: 900`, `refreshToken`,
   `refreshTokenExpiresAt`, `user: { id, name, role, canReviewQa }`, `machine: { id, status: "approved" }`, `mustChangePassword`.
   No email, machine hash or session internals.

#### Machine ID per platform

`feature/home/src/commonMain/…/domain/cosmos/MachineIdentity.kt:MachineIdentity.hash`: `machineId` = lowercase hex
SHA-256 of `"autopilot-machine-v1:" + <identifier, surrounding spaces trimmed>`. Only the hash leaves the computer;
neither the identifier nor the hash is logged (`toString` prints only the platform).

| Platform | Identifier | Read by |
| --- | --- | --- |
| macOS | `IOPlatformUUID` from `/usr/sbin/ioreg -rd1 -c IOPlatformExpertDevice` (5-second limit) | `shared/src/jvmMain/…/platform/MachineIdentifier.jvm.kt:DesktopMachineIdentifier` |
| Windows | `HKLM\SOFTWARE\Microsoft\Cryptography\MachineGuid` (64-bit view) through JNA, falling back to `reg query … /reg:64` | the same |
| Linux | First line of `/etc/machine-id`, else `/var/lib/dbus/machine-id`, only when it is 32 hex digits | the same |
| Android | `Settings.Secure.ANDROID_ID` | `shared/src/androidMain/…/platform/MachineIdentifier.android.kt` |
| iOS | `UIDevice.identifierForVendor` (the same while any of the vendor's apps stays installed) | `shared/src/iosMain/…/platform/MachineIdentifier.ios.kt` |

When no identifier can be read, sign-in stops in the app with `ComputerNotIdentified`; nothing is sent. A phone is a
machine like any computer: its first sign-in is recorded as pending until the admin approves it, within the account's
machine limit.

#### Machines

`machines` holds one row per (account, computer), `UNIQUE (user_id, machine_id)`, status `pending`, `approved` or
`revoked` (`backend/database/schema/07_accounts_and_machines.sql`).

- **Approve** (`accountService.ts:approveMachine`) locks the account row, then the machine, counts the account's
  approved machines and refuses with `409 MACHINE_LIMIT_REACHED` at the limit; sets `approved_at`, clears
  `revoked_at`. Approving an approved machine changes nothing. The limit applies to the admin's manual approvals too.
- **Revoke** (`revokeMachine`) sets `revoked_at` and, in the same transaction, revokes every app session on that
  machine row (`revokeAppSessions(…, { machineRowId }, "machine_revoked")`). Website sessions are untouched.
- **Limit** (`user_account.machine_limit`, 1 to 20, default 1, `backend/constants/accounts.ts:MACHINE_LIMIT`):
  lowering it below the approved count answers `409`.

#### Tokens and lifetimes

- **Access token:** JWT with `sub`, `name`, `role`, `email`, `sid` (the `app_sessions.id`), `iat`, `exp` = 15
  minutes (`userService.ts:issueAccessToken`, `APP_ACCESS_TOKEN_TTL_SECONDS`).
- **Every app request** (`appSessionService.ts:appSessionState`) needs the session not revoked and not past
  `expires_at`, its machine `approved` and belonging to the same account, and the account `active`. Otherwise `401
  "Invalid or expired token"`: revoking a machine or disabling an account takes effect on the next request, without
  waiting for the 15 minutes.
- **Refresh token:** 32 random bytes as 64 hex, stored only as SHA-256 in `app_refresh_tokens.token_hash`. Each one
  expires at the earlier of `now + 30 days` (`APP_REFRESH_IDLE_MS`) and the session's `expires_at`
  (`APP_SESSION_MAX_AGE_MS`, 90 days from sign-in).
- **Refresh** (`refreshAppSession`, one transaction, `FOR UPDATE` on the token and session rows):
    1. unknown token → fail; revoked session → fail;
    2. a **retired** token is reuse, unless it is the token retired by the session's most recent refresh and it was
       retired less than 60 seconds ago (`REFRESH_GRACE_MS`, `isGraceRetry`). Reuse revokes the session
       (`revoke_reason = 'reuse_detected'`, a warning log line with the session id);
    3. token or session expired → fail;
    4. no machine, or machine not `approved` → fail; account not `active` → fail;
    5. retire the session's active token, set `last_used_at` and `app_version`, insert a new token.
  Every failure answers `401 "Your session has ended. Sign in again."` (`appAuthController.ts:appRefresh`); a
  success answers a full `AppSession` and counts `app_sign_in`.
- **Logout** (`POST /api/auth/app/logout { refreshToken }`, `revokeAppSessionByToken`): any token of the session,
  current or retired, revokes it (`'logout'`); an unknown token is ignored; always `204`.

#### Password change in the app

`POST /api/auth/app/change-password { currentPassword, newPassword }` (`appChangePassword` → `applyPasswordChange` →
`accountService.ts:changeOwnPassword`): allowed while `must_change_password` is set; only an app token (`sid`). A wrong
current password answers `400 "The current password is not correct."`; a new one equal to the current one `400
"Choose a password different from the current one."`; under 12 characters fails validation. On success: new PBKDF2
hash, `must_change_password = false`, every other app session revoked (`'password_changed'`), every website session
revoked and `session_version` raised; `204`. The session in use carries on.

### Inside the app: tokens, refresh and storage

#### Token handling

`feature/home/src/commonMain/…/domain/cosmos/CosmosSyncEngine.kt`:

- The access token is kept only in memory (`accessToken`, `accessExpiresAt`) and treated as expired 30 seconds early
  (`EXPIRY_MARGIN_MILLIS`). `validAccessToken` refreshes when it has none.
- `authed`: on a `401` it refreshes once (`refreshAccessToken(rejected = token)`) and repeats the call; a second `401`
  ends the session locally (`expireSession`). A `403 PASSWORD_CHANGE_REQUIRED` shows the password form; a `403`
  carrying `MACHINE_REVOKED`, `MACHINE_PENDING` or `ACCOUNT_DISABLED` ends the session with that reason.
- `refreshAccessToken` runs under a mutex, so concurrent calls refresh once. It tries the refresh at most twice with
  the same token (`REFRESH_ATTEMPTS`), relying on the server's 60-second grace for a lost reply. It **saves the new
  refresh token before using the session**; a save failure is `StorageProblem` and the sync retries later.
- `retrying`: network failures and `5xx` are retried with back-off of 2 and 4 seconds (3 attempts, `ATTEMPTS`); a
  `429` waits for `Retry-After` (30 seconds when absent, between 1 and 300 seconds), at most twice. Failed syncs try
  again after 1, 5 and 15 minutes, then every 60 minutes (`retryLaterMillis`).
- One-time operations (browser link, admin writes, password change) are sent once, never retried.
- HTTP (`feature/home/src/jvmMain/…/data/cosmos/KtorCosmosApi.kt`): connect timeout 15 seconds, request 60 seconds;
  only `https` addresses, or `http` to the computer itself for development (`isAllowedBaseUrl`); only an error's
  `code` is read, never its sentence. `401` → `Unauthorized`, `403` → `Forbidden(code)`, `409` → `Conflict(code)`,
  `404` → `NotFound`, `429` → `RateLimited(Retry-After)`, `5xx` → `ServerTrouble`, other `4xx` → `Rejected`, no
  answer → `Offline`.

#### Sign-in results in the app

| Cosmos answer | `CosmosSignInResult` | The sign-in screen shows |
| --- | --- | --- |
| `200` | `SignedIn` | Signed in (or the password form when `mustChangePassword`) |
| `401`, or another `4xx` | `WrongEmailOrPassword` | That email and password don't match a Cosmos account… |
| `403 MACHINE_PENDING` | `MachinePending` | …waiting for the admin's approval… with **Try again** |
| `403 MACHINE_REVOKED` | `MachineRevoked` | The admin removed this computer from your account… |
| `403 ACCOUNT_DISABLED` | `AccountDisabled` | This Cosmos account is disabled… |
| `429` | `RateLimited` | Too many sign-in attempts… |
| No answer | `Offline` | Couldn't reach Cosmos… |
| `5xx`, `404`, `409`, other `403` | `ServerTrouble` | Cosmos isn't responding properly right now… |
| `200`, but secure storage failed | `SecureStorageUnavailable` (the app logs the new session out on Cosmos) | AutoPilot couldn't save your session securely… |
| No machine identifier | `ComputerNotIdentified` (nothing sent) | AutoPilot couldn't identify this computer… |

Messages: `feature/settings/src/commonMain/…/settings/domain/SettingsViewModel.kt:cosmosSignInProblem`,
`cosmosPasswordProblem`, `cosmosProblemText`; `…/settings/ui/components/CosmosSyncSection.kt`.

#### Refresh failure handling

| What happens | The app |
| --- | --- |
| Refresh answers `401` (expired, idle, revoked, reused, machine revoked, account disabled) | Clears the token from secure storage and returns to the sign-in screen: "Your Cosmos session ended. Sign in again." Local data is kept |
| Refresh reply lost (no answer) | One retry with the same token, accepted by Cosmos within 60 seconds |
| New refresh token cannot be saved | Sync fails and retries later; the stored token is now retired, so it works only within the 60-second grace; after that Cosmos treats it as reuse, revokes the session, and the app asks to sign in again |
| Secure storage cannot be read at start | Treated as no saved session: the sign-in screen |
| Access token refused, refresh succeeds | The call is repeated once with the new token |

#### Where the app stores its sign-in

`shared/src/jvmMain/…/platform/CosmosSyncFactory.jvm.kt:createCosmosSync` and
`core/persistence/src/jvmMain/…/preferences/SystemSecurePreferencesStore.jvm.kt:systemSecretBackend`. What is stored
(`CosmosApi.kt:CosmosCredentials`, as JSON): the refresh token, its expiry, the user's id, name and role, and
`mustChangePassword`. Never the access token, the password, the email or the machine ID.

| Platform | Where | Notes |
| --- | --- | --- |
| macOS | Login Keychain, generic password, service `AutoPilot Cosmos`, account `refresh-token`, through `/usr/bin/security` | The value is Base64-encoded and sent on standard input, never as a process argument; a save is read back to confirm it (`MacKeychainSecretBackend`) |
| Windows | `~/.autopilot/secure/AutoPilot_Cosmos-refresh-token.dpapi`, encrypted with DPAPI for the signed-in Windows user | Written to a temporary file, then moved atomically (`WindowsDpapiSecretBackend`) |
| Linux | Secret Service through `/usr/bin/secret-tool`, attributes `service=AutoPilot Cosmos`, `account=refresh-token` | Only when `secret-tool` exists and is executable; value on standard input (`LinuxSecretToolBackend`) |
| Android | A random AES-256-GCM key in the Android Keystore (alias `autopilot_cosmos`, never leaves the Keystore) encrypts the value into a file in the app's private storage | Written to a temporary file, then moved atomically; uninstalling the app removes both |
| iOS | Nothing: Cosmos sync is not created (`NoCosmosSync`) | |

There is deliberately **no fallback** to an ordinary file or preferences. Without a backend (for example Linux without
`secret-tool`) the sign-in screen says AutoPilot can't keep a sign-in on this computer and names what to install
(`UnavailableCosmosSync`), and the app can't be used until it can. Each storage command has a 15-second limit.

#### Sign-out in the app

`CosmosSyncEngine.signOut`: cancels syncs and uploads, forgets the access token, clears secure storage, resets the
Settings state, then calls `POST /api/auth/app/logout` in the background, ignoring failures. The local sign-in is
gone either way; if Cosmos was unreachable, its session ends by itself when the refresh token's 30 days run out.

### The one-time browser link

- **Issue:** `POST /api/auth/app/browser-link` with an empty body, an app token only, on an approved computer, not while
  a new password is required (`appAuthController.ts:appBrowserLink`, `machineService.ts:issueBrowserLink`). Answer:
  `{ url: "<PUBLIC_URL>/link#<token>", expiresIn: 60 }`. The token is 32 random bytes (64 hex), stored only as SHA-256
  in `browser_link_tokens` with the account, the machine row, `expires_at = now + 60 s`
  (`BROWSER_LINK_TTL_SECONDS`).
- **Open:** the app opens the link only when it has the same scheme, host and port as its Cosmos address
  (`KtorCosmosApi.isSameSite`), with `java.awt.Desktop` or `open` / `rundll32` / `xdg-open`
  (`MachineIdentifier.jvm.kt:openInBrowser`). The link is never logged, shown or kept.
- **Redeem:** the token is in the URL fragment, so it never reaches a server log or `Referer`.
  `frontend/src/pages/Link.tsx` reads it, removes it from the address at once, and calls
  `POST /api/auth/browser-link/redeem { token }` once.
  `machineService.ts:redeemBrowserLink` claims it with `UPDATE … SET used_at … WHERE used_at IS NULL AND expires_at >
  now RETURNING`, so of two redeems only one wins, then requires the machine still `approved` and the account
  `active`. Success sets an ordinary website session cookie (`authController.ts:redeemBrowserLink`) and answers
  `{ user: { id, name, role }, mustChangePassword }`. Anything else answers `400 "This link has expired. Open Cosmos
  from the AutoPilot app again."`.

### Passwords, temporary passwords and reset codes

- **Hashing:** PBKDF2-SHA256, 120,000 iterations, 16-byte random salt, 32-byte key, stored as
  `pbkdf2$<iterations>$sha256$<salt>$<hash>`; compared in constant time (`backend/utils/password.ts`).
- **New passwords:** at least 12 characters (`PASSWORD_MIN_LENGTH`), at most 1,024.
- **Temporary passwords:** 18 characters from letters and digits without look-alikes (`utils/tokens.ts:
  newTemporaryPassword`), returned once to the admin; `must_change_password = true`.
- **Reset codes** (`backend/utils/otpStore.ts`, `authController.ts:forgot`, `resetPassword`):
    - 6 digits from `crypto.randomInt`, kept **in memory** only as SHA-256, keyed by the lowercased email; a restart
      forgets them, and a new request replaces the previous code;
    - valid `OTP_TTL_MS` (default 5 minutes); `OTP_MAX_ATTEMPTS` (default 5) wrong tries, then "Too many attempts.
      Request a new code."; a correct code is deleted on use;
    - `POST /api/auth/forgot` answers the same sentence for every email and waits about 350 ms for unknown or
      disabled ones; the code is emailed (`backend/config/mailer.ts:sendOtpEmail`);
    - `POST /api/auth/forgot/reset { email, otp, password }`: on success `changeOwnPassword` with no current session,
      which revokes **every** app and website session, raises `session_version` and clears `must_change_password`.

### The admin bootstrap script

`npm run admin:create -- --email <email> --name "<name>" [--replace]` (`backend/scripts/adminCreate.ts`, logic in
`accountService.ts:createAdmin`). On the server it runs through the `db-admin` service.

- The password is typed twice on the terminal, each character shown as `*`, never as an argument; it refuses without
  a terminal. `--password-from-stdin` works only with `NODE_ENV=test`.
- Under a PostgreSQL advisory lock in one transaction: refuses while an admin exists unless `--replace`; makes an
  existing account with that email the admin (new password, `active`, no forced change, all its sessions ended) or
  creates a new one; every other admin becomes an ordinary account.
- Prints only "Admin account created." or "The account is now the admin."; logs an audit line `admin.create`.

### Logging and audit lines

| Logged | Never logged |
| --- | --- |
| Every request: request id, method, a path with identifiers replaced by `:id`, status, duration (`backend/config/logger.ts:requestLogger`, `utils/logSafety.ts:safePath`) | Passwords, password hashes, temporary passwords |
| Admin actions with `audit: true`, the actor and record ids: `account.create`, `account.update` (fields changed, never the name), `account.reset_password`, `machine.approve`, `machine.revoke`, `admin.create` (`auditAdminAction`) | Access and refresh tokens, session keys, browser-link tokens, cookies, `Authorization` headers |
| "Password changed" with the account id | Reset codes (a mock email in development may show the first two digits only, with `EMAIL_DEBUG_LOG`) |
| "Refresh token reused; app session revoked" with the session id | The full `User-Agent`, client addresses in session rows |
| "OTP email sent" with a masked email | Machine identifiers and their hashes (in AutoPilot); request bodies |
| Ended website sessions deleted (count) | Names and emails in audit lines |

The logger also redacts `password`, `token`, `otp`, `refreshToken`, `accessToken`, `authorization` and `cookie` keys
wherever they appear. AutoPilot logs only plain events ("Signed in to Cosmos", "Cosmos session ended: …", "Signed out
of Cosmos"); `CosmosSession`, `CosmosCredentials` and `MachineIdentity` never print secrets in `toString`.

### Rate limits

All over 15 minutes, answering `429 { error }` with `RateLimit` and `RateLimit-Policy` headers
(`backend/middleware/rateLimits.ts`). Keys are the account id when the request is already authenticated, otherwise the
client address (`CF-Connecting-IP` behind the tunnel when `TRUST_CF_CONNECTING_IP` is set, `utils/clientAddress.ts`).
On `/api/auth` the limiter runs before authentication, so those limits are per address.

| Limiter | Routes | Limit |
| --- | --- | --- |
| `authLimiter` | `POST /api/auth/login`, `/mobile/login` | 30 |
| `otpLimiter` | `POST /api/auth/forgot`, `/forgot/reset` (one shared count) | 10 |
| `appLoginLimiter` | `POST /api/auth/app/login` | 10 **failures** (`2xx`, `3xx` and `403` do not count) |
| `appRefreshLimiter` | `POST /api/auth/app/refresh`, `/app/logout` | 60 |
| `changePasswordLimiter` | `POST /api/auth/change-password`, `/app/change-password` | 10 |
| `browserLinkLimiter` | `POST /api/auth/app/browser-link`, `/browser-link/redeem` | 30 |
| `websiteSessionsLimiter` | `/api/auth/sessions…` | 120 |
| `adminReadLimiter` / `adminWriteLimiter` | `/api/admin/…` reads / writes | 600 / 120 |

### Database tables and cleanup jobs

| Table | Holds | Secret columns | Cleanup |
| --- | --- | --- | --- |
| `user_account` | `role`, `status`, `machine_limit`, `must_change_password`, `last_sign_in_at`, `session_version`, password hash; name and phone encrypted | `password_hash` (PBKDF2) | — |
| `website_sessions` (`12_website_sessions.sql`) | `id`, `user_id`, `label`, `created_at`, `last_used_at`, `expires_at`, `revoked_at` | `token_hash` (SHA-256 of `wsk`) | `pruneWebsiteSessions`: rows revoked or expired more than 30 days ago, at start-up and every 24 hours (`startWebsiteSessionRetention`, `backend/index.ts`) |
| `app_sessions` (`04_app_sessions.sql`, `07_…`) | `id`, `user_id`, `machine_id`, `device_name`, `app_version`, `created_at`, `last_used_at`, `expires_at`, `revoked_at`, `revoke_reason` (`logout`, `reuse_detected`, `machine_revoked`, `account_disabled`, `password_reset`, `password_changed`) | — | None |
| `app_refresh_tokens` | `session_id`, `created_at`, `expires_at`, `retired_at` | `token_hash` (SHA-256) | None (deleted with their session) |
| `machines` (`07_…`) | `machine_id` (already a hash), `label`, `platform`, `status`, `first_seen_at`, `last_seen_at`, `approved_at`, `revoked_at` | — | None |
| `browser_link_tokens` (`07_…`) | `user_id`, `machine_id`, `created_at`, `expires_at`, `used_at` | `token_hash` (SHA-256) | None |
| `machine_links` | The retired browser machine links; no longer read or written | — | Dropped only with the owner's approval |

Reset codes are not in the database at all. Deleting an account cascades to its sessions, tokens, machines and links.

### End-to-end sequences

#### Website sign-in and renewal

```text
Browser                         Cosmos                                   Database
  │ POST /api/auth/login {email,password}
  │──────────────────────────────>│ rate limit (30/15 min), PBKDF2 check
  │                               │ active? ──────────────────────────────> user_account
  │                               │ INSERT website_sessions (hash of wsk, label, +180 d)
  │ 200 {user}  Set-Cookie: cosmos_token=JWT{sub,sv,wsid,wsk} Max-Age 180 d
  │<──────────────────────────────│
  │ GET /api/… (cookie)           │
  │──────────────────────────────>│ verify JWT; row live + hash + same user; active; sv current
  │                               │ last_used_at ≥ 10 min ago? → UPDATE last_used_at, expires_at +180 d
  │ 200 (+ renewed cookie)        │                          and re-sign the same claims
  │<──────────────────────────────│
```

#### App sign-in and machine approval

```text
AutoPilot                       Cosmos                                   Admin (website or app)
  │ POST /api/auth/app/login {email,password,deviceName,machineId,platform}
  │──────────────────────────────>│ password, active, enrolMachine → pending
  │ 403 MACHINE_PENDING           │
  │<──────────────────────────────│                    GET /api/admin/machines?status=pending
  │  "waiting…" [Try again]       │<───────────────────────────────────────│
  │                               │  POST /api/admin/machines/:id/approve  │
  │                               │<───────────────────────────────────────│ (409 at the limit)
  │ Try again: same request       │ audit machine.approve
  │──────────────────────────────>│ approved → app_sessions + refresh token
  │ 200 AppSession                │
  │<──────────────────────────────│
  │ save refresh token in Keychain / DPAPI / Secret Service; access token in memory; sync
```

#### App refresh

```text
AutoPilot                                   Cosmos
  │ access token missing or < 30 s left, or a 401
  │ POST /api/auth/app/refresh {refreshToken}
  │────────────────────────────────────────>│ lock token + session; reuse? (60 s grace for the last one)
  │                                         │ expired? machine approved? account active?
  │                                         │ retire old token, insert new, last_used_at, app_version
  │ 200 AppSession (new refresh token)      │
  │<────────────────────────────────────────│
  │ save the new refresh token first, then use the access token
  │ (reply lost → one retry with the same token; 401 → wipe storage, "sign in again")
```

#### Open Cosmos

```text
AutoPilot ── POST /api/auth/app/browser-link ──> Cosmos: INSERT browser_link_tokens (hash, +60 s)
AutoPilot <─ {url: …/link#token, expiresIn: 60}
AutoPilot ── opens default browser (same host only) ──> /link page removes #token from the address
Browser ──── POST /api/auth/browser-link/redeem {token} ──> UPDATE … used_at … RETURNING (one winner)
Browser <─── Set-Cookie: cosmos_token (new website session) ──> dashboard
```

#### Sign-out

```text
Website:  POST /api/auth/logout ──> clear cookie, then UPDATE website_sessions SET revoked_at (by wsid + key hash)
App:      wipe secure storage + memory ──> (background) POST /api/auth/app/logout {refreshToken}
                                            ──> UPDATE app_sessions SET revoked_at, revoke_reason='logout'
```

#### Password change and reset

```text
Website change:  check current ──> new hash, must_change_password=false
                 ──> revoke ALL app sessions + ALL website sessions, session_version+1
                 ──> new website session cookie for this browser
App change:      the same, except the app session in use is kept (204); the app drops its access token and refreshes
Email reset:     forgot → 6-digit code by email (5 min) → forgot/reset → revoke everything, session_version+1
Admin reset:     new temporary password (shown once), must_change_password=true → revoke everything, session_version+1
```

#### Disabling an account and revoking a computer

```text
Disable:  PATCH /api/admin/accounts/:id {status:"disabled"} ──> status=disabled
          ──> revoke all app sessions ('account_disabled') + all website sessions, session_version+1, audit line
          next request from any browser or app ──> 401; app sign-in ──> 403 ACCOUNT_DISABLED (after a right password)
Revoke:   POST /api/admin/machines/:id/revoke ──> status=revoked, revoke that machine's app sessions
          next app request ──> 401 → app refresh ──> 401 → "session ended"; sign-in ──> 403 MACHINE_REVOKED
```

### Limits and timings

| What | Value | Source |
| --- | --- | --- |
| Website session idle limit (cookie `Max-Age`, token `exp`, row `expires_at`) | 180 days | `backend/constants/accounts.ts:WEBSITE_SESSION_IDLE_SECONDS` |
| Website session absolute limit | None | — |
| Website renewal, at most every | 10 minutes | `WEBSITE_SESSION_RENEW_AFTER_SECONDS` |
| Ended website sessions kept | 30 days, pruned every 24 hours | `WEBSITE_SESSION_RETENTION_DAYS` |
| Signed-in browsers listed | 100 | `WEBSITE_SESSION_LIST_LIMIT` |
| App access token | 15 minutes (app treats it as expired 30 s early) | `APP_ACCESS_TOKEN_TTL_SECONDS`; `CosmosSyncEngine.EXPIRY_MARGIN_MILLIS` |
| App refresh token unused | 30 days | `APP_REFRESH_IDLE_MS` |
| App session maximum | 90 days from sign-in | `APP_SESSION_MAX_AGE_MS` |
| Refresh retry grace | 60 seconds, last retired token only | `REFRESH_GRACE_MS` |
| Browser link | 60 seconds, once | `BROWSER_LINK_TTL_SECONDS` |
| Reset code | 6 digits, 5 minutes, 5 wrong tries, in memory | `OTP_TTL_MS`, `OTP_MAX_ATTEMPTS`, `utils/otpStore.ts` |
| Password length | 12 to 1,024 characters | `PASSWORD_MIN_LENGTH`, `validation/schemas.ts` |
| Temporary password | 18 characters | `TEMPORARY_PASSWORD_LENGTH` |
| Machine limit | 1 by default, 1 to 20 | `MACHINE_LIMIT` |
| `deviceName` / machine label | 1 to 60 characters | `appLoginBody`, `machines.label` |
| PBKDF2 iterations | 120,000 | `utils/password.ts` |
| App HTTP timeouts | connect 15 s, request 60 s, socket 30 s | `KtorCosmosApi` |
| App retries | 2 s and 4 s back-off; later 1, 5, 15, then 60 minutes; `429` waits 1 to 300 s, twice | `CosmosSyncEngine` |
| Secure-storage and identifier commands | 15 s and 5 s | `SystemSecurePreferencesStore.jvm.kt`, `MachineIdentifier.jvm.kt` |
| Rate limits | See [Rate limits](#rate-limits) | `middleware/rateLimits.ts` |

### Error codes

Errors are `{ "error": "<sentence>", "code"?: "<CODE>" }`. The website shows the sentence as it is; AutoPilot reads
only the status and `code` and shows its own text (Part 1, Common messages).

| Status | `code` | Sentence | When | Website shows | App does |
| --- | --- | --- | --- | --- | --- |
| `400` | — | email and password are required | Website sign-in without both | The sentence | — |
| `400` | — | This link has expired. Open Cosmos from the AutoPilot app again. | Used, expired or unknown link, or machine or account no longer allowed | The sentence and **Go to sign-in** | — |
| `400` | — | OTP not found / OTP expired / Too many attempts / Invalid OTP… | Reset code checks | The sentence | — |
| `400` | — | Invalid OTP or email | Reset for an unknown or disabled email | The sentence | — |
| `400` | — | The current password is not correct. / Choose a password different from the current one. | Password change | The sentence | "That current password isn't right…" |
| `400` | — | Validation message | Body or parameters outside the schema | The sentence | Sign-in: wrong email or password |
| `401` | — | Invalid email or password | Unknown email or wrong password | The sentence | Wrong email or password |
| `401` | — | Authorization required / Invalid or expired token | No token, bad or expired token, ended session, revoked machine, disabled account | Goes to the sign-in page | Refreshes once, then "session ended" |
| `401` | — | Your session has ended. Sign in again. | Any refresh failure | — | Wipes storage, "session ended" |
| `403` | `ACCOUNT_DISABLED` | This account is disabled. Ask the admin. | Sign-in after a right password | The sentence | "This Cosmos account is disabled…" |
| `403` | `MACHINE_PENDING` | This computer is waiting for the admin's approval. | App sign-in on a waiting computer | — | Message and **Try again** |
| `403` | `MACHINE_REVOKED` | This computer is no longer approved for this account. Ask the admin. | App sign-in on a revoked computer | — | "The admin removed this computer…" |
| `403` | `PASSWORD_CHANGE_REQUIRED` | Choose a new password before you continue. | Any other route while a new password is required | The Set your own password screen | The password form |
| `403` | — | This origin is not allowed. | A foreign `Origin` | — | — |
| `403` | — | You do not have permission to do this. | Admin route for an ordinary account | The sentence | "Not allowed" |
| `403` | — | Manage signed-in browsers on the Cosmos website. | Signed-in browsers with an app token | — | — |
| `403` | — | Change the password in the AutoPilot app. / Open Cosmos from the AutoPilot app. | Website route with an app token, or the reverse | — | — |
| `404` | — | That browser is not signed in. | Signing out a browser that is not a live session of the account | The sentence | — |
| `404` | — | (not found) | `POST /api/auth/register`: registration is gone | — | — |
| `409` | `MACHINE_LIMIT_REACHED` | This account already has as many approved computers as its limit… | Approve beyond the limit | The sentence | Explains the limit |
| `409` | — | An account with this email already exists. / The admin account can't be disabled. / …Revoke one before lowering the limit. | Admin account changes | The sentence | "Conflicts with what Cosmos already has" |
| `429` | — | The limiter's sentence | Rate limits | The sentence | Waits for `Retry-After`, or "Too many…" |

## Found while writing

Where the code and a document disagree, this page follows the code. Nothing was changed in either project.

1. **Revoked computers and disabled accounts after sign-in answer `401`, not `403`.** After sign-in, Cosmos answers a
   revoked machine or a disabled account with `401 "Invalid or expired token"` on requests and `401 "Your session has
   ended. Sign in again."` on refresh (`authenticate.ts:resolveAccess`, `appAuthController.ts:appRefresh`). AutoPilot's
   `30_HOW_AUTOPILOT_WORKS.md` says `MACHINE_REVOKED` and `ACCOUNT_DISABLED` "later on any request or refresh, end the
   session and Settings says why"; in practice Settings shows only the general "Your Cosmos session ended", and the
   reason appears when the person signs in again. The app's `CosmosSyncEngine.endsSession` handling of those codes
   after sign-in (including `MACHINE_PENDING`, mapped to "removed") is never reached today.
2. **The app does not show Cosmos's password-change sentences.** The contract (03, "Signing in from the app") says
   the `400` sentence for a wrong current password or an unchanged one is shown "as it is". `KtorCosmosApi` reads only
   `code`, and the app shows its own "That current password isn't right…" for both cases, including a new password
   equal to the current one.
3. **`deviceName` example.** The contracts give `AutoPilot on MacBook`; the app sends the operating system
   (`AutoPilot on macOS`, `…Windows`, `…Linux`) on purpose (`CosmosSyncFactory.jvm.kt:desktopName`).
4. **Linux machine ID.** The contract names only `/etc/machine-id`; the app falls back to `/var/lib/dbus/machine-id`
   and accepts only a 32-hex-digit first line (`DesktopMachineIdentifier.parseMachineIdFile`).
5. **Email reset ends every session, not "the other sessions".** The Cosmos handbook (04.1, "Signing in on the
   website") says the reset "ends the other sessions"; `resetPassword` calls `changeOwnPassword` without a current
   session, so every app and website session ends (as the handbook's own table says).
6. **`admin:create` echoes `*`.** The handbook (04.1) says the password is read "without echo"; the script shows a `*`
   for each character (`adminCreate.ts:askHidden`). Nothing secret is shown either way.
7. **No cleanup for app sessions, refresh tokens, machines or browser links.** Only `website_sessions` is pruned.
   Ended `app_sessions`, every retired `app_refresh_tokens` row (one per refresh) and used or expired
   `browser_link_tokens` stay until the account is deleted. Not a doc disagreement, but the tables only grow.
8. **The forgotten-password dialog hides its own success message.** `frontend/src/pages/Login.tsx:handleForgotSubmit`
   sets "Password updated. Sign in with your new password." and closes the dialog in the same step, so the message is
   never seen (until the dialog is reopened).
9. **One misleading refusal sentence.** A website session calling `POST /api/auth/app/change-password` is told "Change
   the password in the AutoPilot app." (`appAuthController.ts:appChangePassword`), the same sentence the website route
   gives an app token.
10. **`01_QA_SYNC_API.md`, "Signing in"** still shows the login body as `{ email, password, deviceName }` and an
    `AppSession` without `machine` and `mustChangePassword`; 03 says it replaces that section, but 01 itself does not
    point there.
