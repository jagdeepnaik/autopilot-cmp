# 01 — Module layers

**Type:** reference · **Layer:** foundation · **Checked:** 2026-12-22

## Overview

The project is split into layers, and each layer may use only the layers before it. This keeps reusable code free of product code. A check fails the build when a module reaches the wrong way.

## Technical

```text
shells -> shared (composition) -> feature:* -> autopilot:* -> foundation:* -> core:*
```

| Layer | Folder | Rule |
| --- | --- | --- |
| Core | `core/<concern>/` | Never names the product; uses only the core modules in the `coreAllowed` map of the root `build.gradle.kts`. |
| Foundation | `foundation/<name>/` | Not used by AutoPilot yet (decision C01). Uses core only. |
| App layer | `autopilot/<name>/` | Names the product; uses core and foundation. |
| Features | `feature/<name>/` | Use lower layers and `feature:shared`; never another concrete feature. |

Commands: `./dev check` runs `./gradlew verifyFeatureModuleBoundaries` (the layers), `private/scripts/check_core_neutral.py`
(product words in `core/`, against a baseline that only shrinks, `--update` lowers it, `--init` writes the first one) and
`private/scripts/check_platform_version.py`. Move a module and rename its package in one step with
`private/scripts/move_module.py <old path> <new path> <old package> <new package>`.
