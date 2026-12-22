# C05 — The AMC client is its own module, `autopilot/network`

**Type:** decision · **Status:** accepted · **Date:** 2026-12-22

## Overview

The code that talks to AMC over the internet now has its own module. It no longer sits inside the Home feature. The
messages sent to AMC and received from it are exactly the same as before.

## Technical

**Context.** C03 left the AMC client in `feature:home` because it was tied to `Sha256`, the SMY progress rules and
three types in `feature:shared` (`AmcSync.kt`). The owner approved all phases on 22 December 2026.

**Decision.** Four small moves, each compiled and tested:

1. `Sha256` moved to `core:common` (`com.amc.common.hash.Sha256`, now public, with its test vectors in
   `core/common`'s `Sha256Test`).
2. The SMY wire models `AmcSmyModule` and `AmcSmyProfile` moved out of `SmyProgress.kt`; the SMY rules (building
   profiles from records, the outbox) stay in `feature:home`.
3. `AmcStreamEvent`, `DownloadWriteException`, `QaBankStatus` (from `feature:shared`) and `LatestBuild` (from
   `feature:shared`'s update code) moved with the client, because they are part of what the client returns or throws.
4. `AmcApi`, the wire models, `AmcQaStore`, `NoAmcQaStore`, `KtorAmcApi`, the `gzip` actuals and `KtorAmcApiTest` moved
   to `autopilot/network`, package `com.amc.autopilot.network`.

`AmcSyncEngine` (the sync rules) and `SqliteAmcQaStore` (files) stay in `feature:home`: they are rules and storage,
not the HTTP contract. `feature:shared` and `shared` depend on `autopilot:network`.

**Options considered.** Keeping the models in `feature:shared` and only moving Ktor (rejected: the layer rule forbids
`autopilot` using a feature). Keeping the old package names (rejected: a module owns its package).

**Consequences.** `KtorAmcApiTest` (19 tests, moved unchanged apart from imports) passes in the new module, so the wire
format, paths and headers are as before. Test totals: 996 before the structure steps, 1,019 after the picture tests,
`core:common`'s Sha256 tests and this move (`feature:home` lost the 19 client tests and one Sha256 test, which moved).

**Where applied.** `autopilot/network/`, `feature/home`, `feature/shared`, `shared`, `core/common`,
`private/docs/autopilot/30_HOW_AUTOPILOT_WORKS.md`.
