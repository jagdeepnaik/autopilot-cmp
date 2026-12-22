# C03 — The app layer, and what is not moved yet

**Type:** decision · **Status:** accepted · **Date:** 2026-12-22

## Overview

The app's own code now has its own layer, `autopilot/`; a few pieces are deliberately left for later.

## Technical

**Context.** Moved: `autopilot/automation` (mouse, keyboard, front app), `autopilot/localbridge` (link to the Chrome extension) and `autopilot/database` (Room and the Q&A files). Not moved: the AMC client (`autopilot/network`), the top-level routes (`autopilot/navigation`), `core:shell`, `AppDefinition` and the App.kt start-up order.

**Decision.** Move only what can be proved unchanged with the existing tests. The AMC client models are tied to Sha256, the SMY progress rules and contracts in `feature:shared` (`AmcSync.kt`: `AmcStreamEvent`, `QaBankStatus`); the routes sit in `core:ui`; the desktop shell is one piece of `shared`. Splitting them needs several smaller steps with their own proofs.

**Options considered.** Do everything in one pass (rejected: the wire format must not change and the tests would stop proving it).

**Consequences.** A MAJOR step of the same plan remains: first move `Sha256` to `core:common`, split the SMY wire models from the SMY rules, move `AmcApi` and `KtorAmcApi` to `autopilot/network`, then the routes and the definition. `KtorAmcApiTest` is the wire-format proof for that step.

**Where applied.** `private/docs/autopilot/`, `private/plans/` (local plan).
