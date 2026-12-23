# The phone app: a monitor

**Type:** explanation · **Layer:** autopilot · **Checked:** 2026-12-23

## Overview

This page explains the AutoPilot phone app, which monitors SMY progress and Q&A review. On Android it also runs routines, while the iPhone is only a monitor. It covers who uses it, its tabs, several accounts, notifications, live assessments, the code and the tests.

## Technical

AutoPilot on Android and iOS monitors SMY progress and Q&A review (owner decisions, 1 December 2026). Android also runs
routines (the auto-clicker), as it did before 1.15.0; iPhone is only the monitor. The desktop app is unchanged.

## Who uses it

- **AutoPilot users and reviewers only.** The phone signs in through AutoPilot's namespace,
  `/api/apps/autopilot/v1` (shared contract 07). The admin signed in on a phone sees "Use the AMC website" and a
  sign-out button.
- **Each phone is a machine.** Its first sign-in is recorded as pending, and the admin approves it in AMC (Accounts
  and machines), within the account's machine limit, as for any computer. An account may have many machines.

## Tabs

- **Android:** Home, Progress, Review (reviewers), Live, Settings. The account is inside Settings, with switching
  accounts in its top bar.
- **iPhone:** Progress, Review (reviewers), Live, Account.

Phones show the tabs as a bottom bar. Tablets, opened foldables and a phone turned sideways show them as a rail at the
side, with a top bar that shrinks as you scroll, and do not swipe between them
([C10](../decisions/C10_TABLET_FRAME_AND_TOP_BAR.md)).

| Tab | Who | What |
| --- | --- | --- |
| Progress | everyone | SMY progress (contract 08, "Reading progress in AutoPilot"), with status, sort and computer as compact menus. A reviewer sees every profile; a user sees the profiles their own computers sent, with each person's combined progress, and can filter by computer. |
| Review | reviewers (and the admin) | Answers waiting (approve, reject), the Q&A database (search, correct, retire, restore) and the copies to compare and decide (contracts 01 and 06). |
| Account | everyone | Who is signed in, their role, the other accounts on the phone, Add account, and sign-out. |

Review shows when the sign-in or the last refresh said `canReviewQa`; AMC checks the permission again on every
request.

## Several accounts

A phone keeps several AutoPilot accounts and switches between them, like apps that hold more than one sign-in (owner
decision, 1 December 2026; phones only, desktop keeps one).

- **Add account** keeps the signed-in session and opens the sign-in screen, which offers Cancel and "Or continue as"
  for every kept account. Signing in to an account that is already kept replaces its kept session, which is ended on
  AMC.
- **Switching** needs no password: the kept session becomes the signed-in one and is checked at once. A session that
  AMC ended while it was kept (expired, phone revoked, account disabled) brings the sign-in screen back.
- **Signing out** ends only the signed-in session; the most recently used kept account takes over.
- Each account enrols the phone as its own machine (AMC keys machines by account and machine ID), so the admin
  approves the phone once per account, within each account's machine limit.
- Storage: the other sessions sit in platform secure storage beside the signed-in one (Android Keystore-sealed
  `secure/amc-kept-accounts.bin`; iOS Keychain account `kept-accounts`), as `AmcKeptAccounts`.
- Every monitor view model is keyed by the account id and the monitor's tabs return to their first screen on a
  switch (`ResetOnAccountSwitch`), so one account's data never shows under another.

## Notifications

The phone notifies only the important SMY progress points (owner decision, 2 December 2026; Android and iPhone): an
assessment passed, a certificate saved, all ten modules finished. One notice per person; a newer one replaces it.

- **Setting:** Android Settings → Notifications → **Progress notifications**; on iPhone in Account. On by default; the
  phone's own permission is asked for only when the person taps **Allow** under it or turns it on, never at start
  (owner decision, 5 December 2026). Turning it off removes what is shown and stops the
  background checks; progress made while it is off is never announced later.
- **How:** `SmyProgressAlerts` reads `GET /smy/profiles` every 5 minutes while the app is alive, and from the phone's
  background check: Android's `JobScheduler` (`ProgressCheckJob`, about every 15 minutes, kept after a restart) or
  iOS's app refresh (`com.jagdeep.autopilot.progress-check`; iOS decides when, and not after the app is swiped away).
  There is no push service, so a notice can be minutes late.
- **What it compares:** the figures last seen, per account, in the `progress_alerts` document (ids and counts, no
  names). The first look at an account or a person is silent. A failed check changes nothing.
- A person's name is hidden on a locked Android screen that hides private notifications.

## Live assessments (Android and iPhone)

SMY progress → **Live assessments** (contract 09; owner decision, 2 December 2026) shows the assessments running on this
account's own computers, and asks for the answers their bank doesn't have.

- **Connection:** `LiveMonitor` holds one while the app is on screen, or, with **Keep monitoring with the app closed**,
  all the time through `LiveMonitorService` (a foreground service with a permanent notification). The service starts
  the first time the Live tab is shown after AutoPilot starts, not at start. Its notification has **Close**; closing it
  (or swiping it away) stops the service, and it doesn't start again until AutoPilot starts anew or the switch is
  turned on again (owner request, 7 December 2026). It answers AMC's checks at once, so a computer knows a phone is
  really there. The processor is kept awake only during an assessment.
- **A question** rings on its own high-priority channel, again every 30 seconds, until it is answered or gone. A tap opens
  the screen; an option is chosen first and then sent, so a stray tap never answers. The first answer from any of the
  account's phones wins.
- **Battery:** the phone may still stop AutoPilot; the screen offers the app's battery settings while it is restricted.
- The admin has none (the phone app isn't for the admin); another account on the phone is connected only while it is the
  one in use.
- **iPhone** (no push service; owner decision, 2 December 2026): the same screen and ringing, but connected only while
  AutoPilot is open on screen. "Keep monitoring with the app closed" isn't offered (`canRunInBackground` is false). The
  display stays on while a computer's assessment is connected, because locking the phone ends the connection; leaving
  the app ends it at once and removes its question notifications.

## Code

- `feature/monitor/…/live/`: the client and the screen; `shared/…/notifications/LiveAlerts.kt` (ringing, background);
  `shared/androidMain/…/platform/LiveNotifier.android.kt` (notifications and the service), `LiveNotifier.ios.kt`.

- `feature/monitor/…/smy/domain/ProgressNotices.kt` (what is news), `shared/…/notifications/SmyProgressAlerts.kt` (the
  checks), `shared/…/platform/ProgressNotifier.*` (the phone), `feature/shared/…/notifications/ProgressAlerts.kt` (the
  setting's contract).

- `feature/monitor`: the screens, their view models and the namespace client (`data/MonitorApi.kt`), with their
  own screens for Q&A and SMY. Its `kit` package holds the few list, state and dialog components they need.
- `feature/shared/…/amc/AmcSync.kt`: `AmcRequests`, one signed-in call to any route of the namespace. The sync
  engine (`AmcSyncEngine.requests`) adds and refreshes the token; the monitor never sees one.
- `shared/…/presentation/navigation/MonitorHost.kt`: the iPhone shell, and Android's tabs
  (`androidTopLevelRoutes`), which `App.kt` shows with the routines' `AppNavHost` (its `extraEntries` add the
  monitor's screens). `platform/RoutinesHere.kt` says where routines run.
- `AmcSyncEngine` `addAccount`, `cancelAddAccount`, `switchAccount` and its `kept` store; the sign-in screen's
  kept accounts (`feature/settings/…/AmcSignInScreen.kt`).
- iOS sign-in: `KtorAmcApi` is common code with the Darwin engine; the refresh token is kept in the Keychain
  (`core/persistence/…/KeychainSecurePreferencesStore.kt`, this device only); the machine identifier is
  `identifierForVendor` (contract 04).

## Tests

`feature/monitor/src/commonTest` (namespace calls, error mapping, the decide body, tabs per role),
`AmcSyncEngineTest` (the reviewer flag, namespace requests, adding, cancelling, switching and signing out of kept
accounts), `AmcSignInScreenUiTest` (kept accounts and Cancel) and `KtorAmcApiTest` (namespace paths, encoded
ids, no `auth` paths).
