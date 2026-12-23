# AutoPilot Documentation

Start with the group you need. All links are local to this repository.

<!-- docs-index:begin -->
| Group | Pages | Contents |
|---|---|---|
| [Common guides](common/00_INDEX.md) | 11 | Any CMP project: the project standard and migration guide, Git, SSH, Windows build and install guides, the home server and virtual machines. |
| [Foundation guides](foundation/00_INDEX.md) | 2 | Any app on `core` and `foundation`: the module layers, the platform version and how to take platform fixes. |
| [AutoPilot guides](autopilot/00_INDEX.md) | 25 | AutoPilot only: how the app works, one-command builds, Windows and Linux builds, the Chrome extension, saved progress, the phone monitor. |
| [Decisions](decisions/00_INDEX.md) | 11 | Why the app's big choices were made: one record per decision (`C01`, `C02` …), each marked foundation or autopilot. |
| [Shared with AMC](shared/00_INDEX.md) | - | The API contract and other documents the backend and the app share. A read-only copy: the source is `~/Projects/Agents/AmcAutoPilotHub/docs/shared/`, copied into both projects by the hub's `tools/sync_shared_docs.py`. |
<!-- docs-index:end -->

## Frequent tasks

- [Command reference: build, run, fetch, sync and data copies](autopilot/20_ONE_COMMAND_BUILDS.md)
- [Legion Windows and Debian VMs](autopilot/21_BUILD_WINDOWS_ON_LEGION.md)
- [Home server setup](common/09_SET_UP_HOME_SERVER_AND_WINDOWS_VM.md)
- [Mac-local VM setup](common/10_SET_UP_MAC_LOCAL_BUILD_VMS.md)
- [CMP project and dev standard](common/01_CMP_PROJECT_STANDARD_AND_MIGRATION.md)
- [Signing in to AMC and sessions (shared with AMC, read-only copy)](shared/04_SIGN_IN_AND_SESSIONS.md)
- [Git guide](common/02_GIT_GUIDE.md)
- [Detailed SSH tutorial and config explanation](common/03_UNDERSTAND_SSH_AND_KEYS.md)

Common guides describe reusable conventions; AutoPilot guides hold actual machine names,
paths and product behavior. Common guides use `01–19`; AutoPilot guides start at `20`.
Each group has a `00_INDEX.md`. Update every link when moving or renumbering a guide,
and keep dated evidence distinct from current instructions.

Last documentation review: 22 December 2026. Repository checks do not imply a new live
build, installation or connection test.
