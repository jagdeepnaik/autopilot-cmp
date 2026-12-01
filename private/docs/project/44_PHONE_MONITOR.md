# The phone app: a monitor

AutoPilot on Android and iOS is a monitor, not a routine runner (owner decision, 1 December 2026). Routines run only on
the Mac, Windows and Linux builds. The desktop app is unchanged.

## Who uses it

- **AutoPilot users and reviewers only.** The phone signs in through AutoPilot's namespace,
  `/api/apps/autopilot/v1` (shared contract 07). The admin signed in on a phone sees "Use the Cosmos app" and a
  sign-out button; the admin works in the Cosmos app or on the website.
- **Each phone is a machine.** Its first sign-in is recorded as pending, and the admin approves it in Cosmos (Accounts
  and machines), within the account's machine limit, as for any computer. An account may have many machines.

## Tabs

| Tab | Who | What |
| --- | --- | --- |
| Progress | everyone | SMY progress (contract 08, "Reading progress in AutoPilot"). A reviewer sees every profile; a user sees the profiles their own computers sent, with each person's combined progress, and can filter by computer. |
| Review | reviewers (and the admin) | Answers waiting (approve, reject), the Q&A database (search, correct, retire, restore) and the copies to compare and decide (contracts 01 and 06). |
| Account | everyone | Who is signed in, their role, and sign-out. |

Review shows when the sign-in or the last refresh said `canReviewQa`; Cosmos checks the permission again on every
request.

## Code

- `feature/monitor`: the screens, their view models and the namespace client (`data/MonitorApi.kt`), ported from the
  Cosmos app's Q&A and SMY features. Its `kit` package holds the few list, state and dialog components they need.
- `feature/shared/…/cosmos/CosmosSync.kt`: `CosmosRequests`, one signed-in call to any route of the namespace. The sync
  engine (`CosmosSyncEngine.requests`) adds and refreshes the token; the monitor never sees one.
- `shared/…/presentation/navigation/MonitorHost.kt`: the phone shell, chosen in `App.kt` on Android and iOS.
- iOS sign-in: `KtorCosmosApi` is common code with the Darwin engine; the refresh token is kept in the Keychain
  (`core/persistence/…/KeychainSecurePreferencesStore.kt`, this device only); the machine identifier is
  `identifierForVendor` (contract 04).

## Tests

`feature/monitor/src/commonTest` (namespace calls, error mapping, the decide body, tabs per role),
`CosmosSyncEngineTest` (the reviewer flag and namespace requests) and `KtorCosmosApiTest` (namespace paths, encoded
ids, no `auth` paths).
