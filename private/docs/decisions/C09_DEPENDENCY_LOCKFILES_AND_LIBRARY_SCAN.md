# C09 — Lockfiles of what ships, checked for known library advisories

**Type:** decision · **Status:** accepted · **Date:** 2026-12-23

## Overview

AutoPilot now writes down the exact versions of every library it ships. A scanner checks that list for known security
problems. On 23 December 2026 it found none.

## Technical

**Context.** OSV-Scanner cannot read Gradle build files; it needs a lockfile. The platform reference reads a CycloneDX
list instead, which needs another plugin.

**Decision.**

1. Gradle dependency locking is on for the three classpaths that ship: `androidApp` `releaseRuntimeClasspath`,
   `desktopApp` `runtimeClasspath` and `shared` `iosArm64CompileKlibraries` (`build.gradle.kts`). The lockfiles are
   `<module>/gradle.lockfile`, tracked.
2. The lock mode is lenient: the desktop lockfile names macOS libraries, and a Windows or Linux build must not fail on
   it. A lock still raises a version to at least the locked one, so after changing a library run
   `./dev security locks`.
3. `./dev security code` rewrites the lockfiles (on the Mac), fails when that changed them, and scans them with
   OSV-Scanner (`osv-scanner.toml`).

**Options considered.** Locking every configuration (rejected: build tools and tests would fill the list and fail
builds); a CycloneDX list as in the reference (rejected: the owner's task asked for lockfiles).

**Consequences.** Libraries used only by the build or the tests are not scanned. Windows- and Linux-only desktop
libraries are not in the list.

**Where applied.** `build.gradle.kts`, `dev`, `osv-scanner.toml`, `*/gradle.lockfile`.
