# C04 — Code packages are com.amc; shipped identifiers keep their values

**Type:** decision · **Status:** accepted · **Date:** 2026-12-22

## Overview

Code packages changed from com.jagdeep to com.amc, but nothing that is already installed changed.

## Technical

**Context.** The platform uses `com.amc.<concern>`. Some identifiers are stored on users' machines or in app stores.

**Decision.** Packages are `com.amc.*`. These keep their old values: the Android application ID, the macOS bundle ID, iOS bundle, background-task and Keychain names, Android intent actions, the desktop window preferences node (`WINDOW_PREFERENCES_NODE`, tested) and the Room schemas (identity hashes unchanged). The six Android manifest components (`MainApplication`, `MainActivity`, `UpdateInstallReceiver`, `AppAccessibilityService`, `LiveMonitorService`, `ProgressCheckJob`) also keep their fully qualified names: those classes live in the old `com.jagdeep.autopilot` package, each with a KDoc or comment saying why, and `private/scripts/check_android_components.py` (run by `./dev check`) pins them. A first version of the rename moved them and was corrected the same day.

**Options considered.** Keep the old packages (rejected: they would differ from the platform).

**Consequences.** Nothing visible changes for people. The old-package classes are the only code outside `com.amc`.

**Where applied.** `shared/.../DesktopWindowPreferences.kt`, `androidApp/src/main/AndroidManifest.xml`, `private/scripts/android_components.json`.
