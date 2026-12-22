# C02 — The unused template modules stay in core

**Type:** decision · **Status:** accepted · **Date:** 2026-12-22

## Overview

Three core modules are not used by AutoPilot and stay where they are.

## Technical

**Context.** `core:network`, `core:notifications` and `core:transfer` came with the template. No module depends on them.

**Decision.** They stay in `core/` as reusable, product-neutral modules. Their tests still run (141 tests). Their product words (mostly the inherited word "zynk") are recorded in `private/scripts/core_neutral_baseline.json`, which only shrinks.

**Options considered.** Delete them (rejected: the owner keeps them for other apps and a deletion is not a refactoring); move them to the app layer (rejected: they are not AutoPilot code).

**Consequences.** Dead code stays until the owner decides otherwise. A later job may remove them.

**Where applied.** `platform.settings.gradle.kts`, `private/scripts/check_core_neutral.py`.
