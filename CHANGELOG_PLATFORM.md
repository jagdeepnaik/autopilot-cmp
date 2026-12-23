# Platform changelog

**Type:** reference · **Layer:** common · **Checked:** 2026-12-23

## Overview

This file lists the changes to the reusable platform part of the project: the `core/` modules, `foundation/` (none
yet), `build-logic/` and `platform.settings.gradle.kts`. The platform has its own version, in `core/VERSION`. A release
is an annotated Git tag `platform-vX.Y.Z`. The platform version and the app version never follow each other. A MAJOR
number means an app that uses the platform must change too.

## Technical

Format: [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), Semantic Versioning. `private/scripts/check_platform_version.py`
checks that `core/VERSION` has a heading here.

## [Unreleased]

## [2.1.2] - 2026-12-23

- `core/`: formatted with ktlint (decision C12) and four empty files removed from `core/persistence`. No API change.

## [2.1.1] - 2026-12-23

- `core/logger`: explicit API mode, with visibility, return types and KDoc on its public names. No API change.

## [2.1.0] - 2026-12-23

- `core/shell`: `SignedInFrame`, the frame of phones (bottom bar) and tablets (navigation rail), keeping the page's state
  when a foldable opens or closes.
- `core/ui`: on `LayoutClass.Tablet`, `AppBarTop` is a top bar that collapses on scroll (`LocalTabletBarScroll`), Back
  keeps its touch size and `TopLevelPager` does not swipe.
- `core/testing-ui`: `TabletFrame` for picture tests; the module now uses `core:shell` and `core:ui`.

## [2.0.0] - 2026-12-22

MAJOR: `core:ui` no longer declares an app's routes (see below), so an app using it must change.

- New `core/shell` (explicit API mode on): `AppDefinition`, `AppBrand`, `AppNavigation`, `LocalAppDefinition`.
- `core/ui`: `layout/LayoutClass` (Phone, Tablet, Desktop, `layoutClassFor`, `ProvideLayoutClass`, window-size
  constants); navigation keeps only marker types (`RouteTopLevel`, new `RouteStart`, `RouteFlow` now empty). **Breaking
  for apps:** an app declares its own top-level routes and registers them for saved state; `AppBarTop` shows Back
  unless the route is a `RouteStart`; `topLevelSavedStateSerializer` and the template routes are gone.
- `core/common`: `com.amc.common.hash.Sha256`, a small SHA-256 for common code (fingerprints and keys, not secrets).
- New `core/testing-ui`: the picture-test harness (`captureWindow`, `savePicture`, `SavedPictures`), JVM only. Every
  `amc.feature` module gets it as a test dependency.

## [1.0.0] - 2026-12-22

First platform release, made by restructuring AutoPilot onto the CMP platform layout.

- `build-logic/`: convention plugins `amc.kmp-base`, `amc.kmp-library`, `amc.feature`, `amc.android-app` and
  `amc.desktop-app`.
- `core/common`, `core/logger`, `core/ui`, `core/persistence` (preference stores only), `core/network`,
  `core/notifications` and `core/transfer`, all under `com.amc.<concern>`.
- `platform.settings.gradle.kts`: the one list of platform modules.
- The module-layer check `verifyFeatureModuleBoundaries` with its `coreAllowed` map, and the neutral-words check
  `private/scripts/check_core_neutral.py` with a baseline that only shrinks.
