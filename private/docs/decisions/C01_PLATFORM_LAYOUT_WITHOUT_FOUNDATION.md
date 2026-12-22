# C01 — AutoPilot uses the platform layers without a foundation layer

**Type:** decision · **Status:** accepted · **Date:** 2026-12-22

## Overview

AutoPilot now follows the shared platform layout, but it has no foundation layer yet.

## Technical

**Context.** The platform layout has core, foundation, app layer and features. The foundation layer holds the calls and tables every app needs from the platform server (sign-in, account, devices, updates). AutoPilot talks to AMC through its own contract and has no such sign-in code today.

**Decision.** AutoPilot has `core/`, `autopilot/` and `feature/` and no `foundation/`. `platform.settings.gradle.kts` lists only core modules. The module-layer check already knows the foundation layer, so adding it later needs no change to the check. No sign-in code is added speculatively.

**Options considered.** Copying the foundation modules and wiring them in (rejected: unused code and a second sign-in beside AMC's); an empty foundation folder (rejected: nothing to hold).

**Consequences.** The AMC client stays with the app until it is moved to `autopilot/network` (see C03). A foundation layer can be added when a second app needs the same server calls.

**Where applied.** `platform.settings.gradle.kts`, `build.gradle.kts` (`verifyFeatureModuleBoundaries`), `CHANGELOG_PLATFORM.md`.
