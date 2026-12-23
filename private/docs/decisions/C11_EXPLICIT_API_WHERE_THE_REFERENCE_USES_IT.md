# C11 — Explicit API mode for the core modules the reference uses it on

**Type:** decision · **Status:** accepted · **Date:** 2026-12-23

## Overview

In two reusable modules every name that other code can use must now be marked and described. Nothing changes in how
the app works.

## Technical

**Context.** C07 turned explicit API mode on for `core:shell` only, after reading SeaQ Studio. The platform reference
(SeaQ) turns it on for `core:logger`, `core:sync`, `core:media` and `foundation:account`.

**Decision.** AutoPilot has one of those, `core:logger`: it now has `explicitApi()`, `public` on its public names
(including the generated `LogConfig`), stated return types and a KDoc line on each. `core:shell` keeps it. Other core
modules stay as in the reference.

**Options considered.** Every core module (rejected: more than the reference does, and `core:ui` alone would be a large
change with no behaviour gain).

**Consequences.** A new public name in these modules without a visibility does not compile. The logger's entries left
the detekt baseline, which fell from 1,028 to 946 with the tablet frame's changes.

**Where applied.** `core/logger`, `detekt-baseline.xml`.
