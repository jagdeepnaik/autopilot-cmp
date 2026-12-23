# C12 — Formatting with Spotless and ktlint

**Type:** decision · **Status:** accepted · **Date:** 2026-12-23

## Overview

A tool now formats all the code in the same way. `./dev format` rewrites the files. `./dev check` refuses a file that
is not formatted. The rules are the same as SeaQ Studio's.

## Technical

**Context.** AutoPilot had no formatter. Lines of several hundred characters and two indentation styles had built up.

**Decision.**

1. Spotless 8.12.0 runs ktlint 1.8.0 on every Kotlin and Gradle file outside `private/` (root `build.gradle.kts`;
   versions in `gradle/libs.versions.toml`). The settings are in `.editorconfig`: the official Kotlin conventions,
   4 spaces, 120 characters.
2. `./dev format` runs `spotlessApply`; `./dev check` runs `spotlessCheck` first.
3. Where a ktlint rule asks for a rename (JNA functions, mixed-case constants, file names), the declaration or file
   has `@Suppress` instead: a rename is not formatting.

**Options considered.** Turning rules off in `.editorconfig` (rejected: the rules would differ from the reference);
formatting only files as they are touched (rejected: every change would carry unrelated layout).

**The detekt baseline.** The reformat gave the same code more lines, so `detekt-baseline.xml` was written again once,
from 946 to 972 entries (owner approval, 23 December 2026). The growth comes from the layout alone: 59 functions and
classes went over the length limits. Other entries only have new signatures, and 33 findings were fixed. This is the one
exception to [C08](C08_DETEKT_WITH_A_BASELINE.md): from here the file may only shrink.

**Consequences.** The one-time reformat touched almost every source file, so `git blame` needs `--ignore-rev` for it.

**Where applied.** `.editorconfig`, `build.gradle.kts`, `gradle/libs.versions.toml`, `dev`, all `*.kt` and `*.kts`.
