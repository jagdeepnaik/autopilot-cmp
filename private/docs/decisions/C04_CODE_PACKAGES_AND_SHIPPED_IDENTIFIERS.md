# C04 — Code packages are com.amc; shipped identifiers keep their values

**Type:** decision · **Status:** accepted · **Date:** 2026-12-22

## Overview

Code packages changed from com.jagdeep to com.amc, but nothing that is already installed changed.

## Technical

**Context.** The platform uses `com.amc.<concern>`. Some identifiers are stored on users' machines or in app stores.

**Decision.** Packages are `com.amc.*`. These keep their old values: the Android application ID, the macOS bundle ID, iOS bundle, background-task and Keychain names, Android intent actions, the desktop window preferences node (`WINDOW_PREFERENCES_NODE`, tested) and the Room schemas (identity hashes unchanged). Android component class names did change (for example the accessibility service), so a person who enabled that service may need to enable it again after updating.

**Options considered.** Keep the old packages (rejected: they would differ from the platform).

**Consequences.** The accessibility-service component name change is the one visible effect; it is noted in `CHANGELOG.md`.

**Where applied.** `shared/.../DesktopWindowPreferences.kt`, `androidApp/src/main/AndroidManifest.xml`.
