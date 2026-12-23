# Decision records

**Type:** reference · **Layer:** autopilot · **Checked:** 2026-12-23

## Overview

These records say why AutoPilot's big choices were made. They are never rewritten: a new record replaces an old one.

## Technical

<!-- docs-index:begin -->
| ID | Decision | Layer | Status | Date |
|---|---|---|---|---|
| [C01](C01_PLATFORM_LAYOUT_WITHOUT_FOUNDATION.md) | AutoPilot uses the platform layers without a foundation layer | autopilot | accepted | 2026-12-22 |
| [C02](C02_INHERITED_CORE_MODULES_STAY.md) | The unused template modules stay in core | foundation | accepted | 2026-12-22 |
| [C03](C03_APP_LAYER_AND_DEFERRED_PIECES.md) | The app layer, and what is not moved yet | foundation | accepted | 2026-12-22 |
| [C04](C04_CODE_PACKAGES_AND_SHIPPED_IDENTIFIERS.md) | Code packages are com.amc; shipped identifiers keep their values | autopilot | accepted | 2026-12-22 |
| [C05](C05_AMC_CLIENT_IN_AUTOPILOT_NETWORK.md) | The AMC client is its own module, `autopilot/network` | autopilot | accepted | 2026-12-22 |
| [C06](C06_NAVIGATION_SHELL_DEFINITION_AND_LAYOUT_CLASS.md) | Navigation routes, the app definition and the layout class | AutoPilot | accepted | 2026-12-22 |
| [C07](C07_STRUCTURE_CHECKS_AND_CODE_SECURITY.md) | Structure checks, explicit API and code security scans | AutoPilot | accepted | 2026-12-22 |
| [C08](C08_DETEKT_WITH_A_BASELINE.md) | detekt checks the Kotlin code, with a baseline that only shrinks | AutoPilot | accepted | 2026-12-23 |
| [C09](C09_DEPENDENCY_LOCKFILES_AND_LIBRARY_SCAN.md) | Lockfiles of what ships, checked for known library advisories | AutoPilot | accepted | 2026-12-23 |
| [C10](C10_TABLET_FRAME_AND_TOP_BAR.md) | Tablets get the navigation rail and a top bar that stays | AutoPilot | accepted | 2026-12-23 |
| [C11](C11_EXPLICIT_API_WHERE_THE_REFERENCE_USES_IT.md) | Explicit API mode for the core modules the reference uses it on | AutoPilot | accepted | 2026-12-23 |
| [C12](C12_FORMATTING_WITH_SPOTLESS_AND_KTLINT.md) | Formatting with Spotless and ktlint | AutoPilot | accepted | 2026-12-23 |
<!-- docs-index:end -->
