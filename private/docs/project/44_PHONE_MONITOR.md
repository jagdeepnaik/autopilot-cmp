# The phone app: a monitor

AutoPilot on Android and iOS monitors SMY progress and Q&A review (owner decisions, 1 December 2026). Android also runs
routines (the auto-clicker), as it did before 1.15.0; iPhone is only the monitor. The desktop app is unchanged.

## Who uses it

- **AutoPilot users and reviewers only.** The phone signs in through AutoPilot's namespace,
  `/api/apps/autopilot/v1` (shared contract 07). The admin signed in on a phone sees "Use the Cosmos app" and a
  sign-out button; the admin works in the Cosmos app or on the website.
- **Each phone is a machine.** Its first sign-in is recorded as pending, and the admin approves it in Cosmos (Accounts
  and machines), within the account's machine limit, as for any computer. An account may have many machines.

## Tabs

- **Android:** Routines, Activity, Progress, Review (reviewers), Settings. Account opens from the account button on
  Progress (`RouteMonitor.Accounts`).
- **iPhone:** Progress, Review (reviewers), Account.

| Tab | Who | What |
| --- | --- | --- |
| Progress | everyone | SMY progress (contract 08, "Reading progress in AutoPilot"). A reviewer sees every profile; a user sees the profiles their own computers sent, with each person's combined progress, and can filter by computer. |
| Review | reviewers (and the admin) | Answers waiting (approve, reject), the Q&A database (search, correct, retire, restore) and the copies to compare and decide (contracts 01 and 06). |
| Account | everyone | Who is signed in, their role, the other accounts on the phone, Add account, and sign-out. |

Review shows when the sign-in or the last refresh said `canReviewQa`; Cosmos checks the permission again on every
request.

## Several accounts

A phone keeps several AutoPilot accounts and switches between them, like apps that hold more than one sign-in (owner
decision, 1 December 2026; phones only, desktop keeps one).

- **Add account** keeps the signed-in session and opens the sign-in screen, which offers Cancel and "Or continue as"
  for every kept account. Signing in to an account that is already kept replaces its kept session, which is ended on
  Cosmos.
- **Switching** needs no password: the kept session becomes the signed-in one and is checked at once. A session that
  Cosmos ended while it was kept (expired, phone revoked, account disabled) brings the sign-in screen back.
- **Signing out** ends only the signed-in session; the most recently used kept account takes over.
- Each account enrols the phone as its own machine (Cosmos keys machines by account and machine ID), so the admin
  approves the phone once per account, within each account's machine limit.
- Storage: the other sessions sit in platform secure storage beside the signed-in one (Android Keystore-sealed
  `secure/cosmos-kept-accounts.bin`; iOS Keychain account `kept-accounts`), as `CosmosKeptAccounts`.
- Every monitor view model is keyed by the account id and the monitor's tabs return to their first screen on a
  switch (`ResetOnAccountSwitch`), so one account's data never shows under another.

## Code

- `feature/monitor`: the screens, their view models and the namespace client (`data/MonitorApi.kt`), ported from the
  Cosmos app's Q&A and SMY features. Its `kit` package holds the few list, state and dialog components they need.
- `feature/shared/…/cosmos/CosmosSync.kt`: `CosmosRequests`, one signed-in call to any route of the namespace. The sync
  engine (`CosmosSyncEngine.requests`) adds and refreshes the token; the monitor never sees one.
- `shared/…/presentation/navigation/MonitorHost.kt`: the iPhone shell, and Android's tabs
  (`androidTopLevelRoutes`), which `App.kt` shows with the routines' `AppNavHost` (its `extraEntries` add the
  monitor's screens). `platform/RoutinesHere.kt` says where routines run.
- `CosmosSyncEngine` `addAccount`, `cancelAddAccount`, `switchAccount` and its `kept` store; the sign-in screen's
  kept accounts (`feature/settings/…/CosmosSignInScreen.kt`).
- iOS sign-in: `KtorCosmosApi` is common code with the Darwin engine; the refresh token is kept in the Keychain
  (`core/persistence/…/KeychainSecurePreferencesStore.kt`, this device only); the machine identifier is
  `identifierForVendor` (contract 04).

## Tests

`feature/monitor/src/commonTest` (namespace calls, error mapping, the decide body, tabs per role),
`CosmosSyncEngineTest` (the reviewer flag, namespace requests, adding, cancelling, switching and signing out of kept
accounts), `CosmosSignInScreenUiTest` (kept accounts and Cancel) and `KtorCosmosApiTest` (namespace paths, encoded
ids, no `auth` paths).
