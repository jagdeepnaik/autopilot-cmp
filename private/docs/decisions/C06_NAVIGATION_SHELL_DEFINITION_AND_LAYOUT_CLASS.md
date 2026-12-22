# C06 — Navigation routes, the app definition and the layout class

**Type:** decision · **Status:** accepted · **Date:** 2026-12-22

## Overview

AutoPilot's list of main pages (Home, Activity, AMC sync, Help, Settings) is now declared by AutoPilot, not by the
reusable UI module. The app says its name, look and pages once, in one value. Every screen now knows whether it is
drawn for a phone, a tablet or the desktop. How the pages look has not changed.

## Technical

**Context.** C03 left three pieces: `autopilot/navigation`, `core:shell` with `AppDefinition`, and the start-up order.
`core:ui` held AutoPilot's five top-level routes, and the rest of the structure (frames, sizes) was not named.

**Decision.**

1. `core:ui/navigation` keeps only marker types: `RouteTopLevel`, `RouteStart` (the start destination: the top bar shows
   the app mark instead of Back) and `RouteFlow`. The unused template routes `RouteFlow.PairDevice` and `Send` are
   deleted.
2. `autopilot/navigation` (`com.amc.autopilot.navigation`) declares `TopLevel.Home` (a `RouteStart`), `Activity`, `Sync`,
   `Help`, `Settings` and registers them for saved state. The saved names of these routes changed with the package;
   they are used only to restore a screen after the system ends the process, so the worst case is opening on Home.
3. `core:shell` (`com.amc.shell`) holds `AppDefinition`, `AppBrand`, `AppNavigation` and `LocalAppDefinition`, copied
   from SeaQ Studio. `shared` declares `AUTOPILOT_APP` (slug, name, shipped application ID, logo, the five tabs in
   order) and `App.kt` reads its start route, order and tabs from it.
4. `core:ui/layout` adds `LayoutClass` (Phone, Tablet, Desktop) and `layoutClassFor`. `App.kt` provides the class and
   the definition to everything below (`ProvideAppEnvironment`).
5. Start-up order in `App.kt`, now documented there: services, saved theme (nothing is drawn before it is read), AMC
   sign-in gate, then the shell for the platform.

**Not done, on purpose.** The shell split of SeaQ Studio (`AppWorkspace`, bottom bar, rail, sidebar) is not adopted:
AutoPilot's desktop shell (status bar, title strip, update entry) and its Android tab shell are product behaviour, and
replacing them would change the screens. A tablet rail, and screens that read `layoutClass()` to differ on a tablet,
are a design change for the owner to approve. Android tablets keep the phone's bottom bar, as before.

**Options considered.** Moving `AdaptiveNavigationScaffold` and the desktop shell into `core:shell` now (rejected:
needs `Spacing` and other SeaQ parts and would alter pictures).

**Consequences.** The picture tests (`./dev shots`) are unchanged by this step. Test totals are in the final report.

**Where applied.** `core/ui`, `core/shell`, `autopilot/navigation`, `shared` (`AutoPilotApp.kt`, `App.kt`), every
feature that names a top-level route.
