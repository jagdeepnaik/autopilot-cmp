# 02 — Platform version and tags

**Type:** reference · **Layer:** foundation · **Checked:** 2026-12-22

## Overview

The reusable platform part of the project has its own version number. A release of it is a Git tag. An app can read the platform changelog to see which fixes to take.

## Technical

The platform is `core/*`, `foundation/*`, `build-logic/` and `platform.settings.gradle.kts`. Its version is in `core/VERSION`
and its history in `CHANGELOG_PLATFORM.md`. A release is the annotated tag `platform-vX.Y.Z`; the first is `platform-v1.0.0`.
`python3 private/scripts/check_platform_version.py` checks that the version has a heading in the changelog. The app version
(`gradle/libs.versions.toml`, `./dev version`) never follows the platform version. A MAJOR platform change means every app
using the platform must change too.
