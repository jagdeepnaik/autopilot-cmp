# C08 — detekt checks the Kotlin code, with a baseline that only shrinks

**Type:** decision · **Status:** accepted · **Date:** 2026-12-23

## Overview

A tool called detekt now reads the code and reports common mistakes and over-long pieces. What was already there is
written in a list, so only new findings stop `./dev check`. The list may only get shorter. This replaces the "no
detekt" part of C07.

## Technical

**Context.** C07 left detekt out because there was no baseline. The owner asked on 23 December 2026 to finish all the
phases; the platform reference (SeaQ) and SeaQ Studio both run detekt 1.23.8.

**Decision.**

1. The detekt Gradle plugin is applied to the root project (`build.gradle.kts`). It reads `core/`, `autopilot/`,
   `feature/`, `shared/`, `androidApp/` and `desktopApp/`, on detekt's defaults plus `detekt.yml`.
2. `detekt.yml` is the reference's file, with `autopilot/` also left out of the two "undocumented public" rules (they
   are for `core` only).
3. `detekt-baseline.xml` holds the 1,028 findings of 23 December 2026 (482 of them undocumented public names in `core`).
   `./gradlew detektBaseline` rewrites it: use it only to shrink the file, never to add an entry.
4. `./dev check` and `./dev security code` run `./gradlew detekt`.
5. Formatting is not detekt's business (line length and import rules are off). AutoPilot has no ktlint or Spotless
   yet, unlike the reference; adding one would reformat many files, so it is a separate job.

**Options considered.** Fixing the findings first (rejected: a large change to behaviour-bearing code in a structure
job).

**Consequences.** A new finding fails the check. Changing a baselined function's signature changes its baseline ID, so
the edit has to fix the finding or move the ID.

**Where applied.** `build.gradle.kts`, `gradle/libs.versions.toml`, `detekt.yml`, `detekt-baseline.xml`, `dev`.
