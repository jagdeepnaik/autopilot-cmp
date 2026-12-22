# C07 — Structure checks, explicit API and code security scans

**Type:** decision · **Status:** accepted · **Date:** 2026-12-22

## Overview

Rules that were only written down are now checked by the computer every time `./dev check` runs. Code security scans
can be run with one command. The features already followed the standard folders, so nothing had to move.

## Technical

**Context.** The platform layout asks for features split into `data`, `domain` and `ui`, screens that read a layout
class instead of measuring the window, Room schemas that do not change in a re-arrangement, and security scans.

**Decision.**

1. `private/scripts/check_feature_packages.py`: every Kotlin file of a feature is in `data`, `domain` or `ui`
   (`monitor` has the areas `qa`, `live`, `smy` with the same three, plus `kit`), and `data` and `domain` import no
   Compose. All four features and `monitor`'s areas passed without moving a file.
2. `private/scripts/check_layout_class.py`: features never use `windowWidth()`, `LocalWindowInfo`,
   `MediumWindowWidth` or `ExpandedWindowWidth`. They read the layout class from `core:ui`.
3. `private/scripts/check_room_schemas.py` with `room_identity_hashes.json`: both Room identity hashes are pinned
   (`AppRoomDatabase` 7e4830bf…, `LearningProgressDatabase` 312b7f8f…). A real schema change needs the owner's approval
   and `--update`.
4. `explicitApi()` is on for `core:shell`, the module the SeaQ reference names for it (its decision C12). SeaQ Studio's
   build files do not turn it on anywhere, so other modules are left as they are.
5. `./dev security code`: gitleaks over `main` and tags, uncommitted and staged changes, and Semgrep (`p/kotlin`,
   `p/secrets`) over the code. `.gitleaks.toml` has one reviewed exception: the `key` in the Chrome extension's
   `manifest.json` is the extension's public key, not a secret. detekt is not added (no baseline exists here).

**Options considered.** Moving `monitor`'s areas into one `data/domain/ui` (rejected: about 100 files of churn for no
behaviour gain). Adding detekt now (rejected: a baseline of findings to review is a separate piece of work).

**Consequences.** On 22 December 2026: gitleaks found nothing in 327 commits and the tags; Semgrep reported nothing.

**Where applied.** `private/scripts/`, `dev`, `.gitleaks.toml`, `core/shell`.
