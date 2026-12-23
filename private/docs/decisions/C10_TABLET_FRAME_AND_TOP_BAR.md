# C10 — Tablets get the navigation rail and a top bar that stays

**Type:** decision · **Status:** accepted · **Date:** 2026-12-23

## Overview

On a tablet, or a foldable opened, AutoPilot now has the navigation at the side and a taller top bar that shrinks as
you scroll. Phones and computers look as before. This replaces the part of C06 that kept the phone's bottom bar on
tablets and did not adopt a shared frame.

## Technical

**Context.** C06 gave every screen a layout class (`Phone`, `Tablet`, `Desktop`) and left tablet layouts for the owner
to approve. On 23 December 2026 the owner asked to finish all the phases.

**Decision.**

1. `core:shell` gets `SignedInFrame`, the one frame of phones and tablets: a single `Scaffold` with the bottom bar on
   phones, or a navigation rail beside it on tablets. One scaffold, so a page keeps its state when a foldable opens or
   closes (a first version with two scaffolds lost it; `SignedInFrameTest` covers this). `App.kt` (Android) and
   `MonitorHost` (iPhone and iPad) use it.
2. On a tablet `AppBarTop` draws Material 3's `MediumTopAppBar` (`core:ui` `AppBarTablet`): a large title at rest that
   collapses into the slim row on scroll. It is never removed, and keeps Back and the actions.
3. On a tablet the top-level pages do not swipe (`TopLevelPager`); the rail is the way to move.
4. The desktop shell is unchanged and stays in `shared` (C06). `core:shell`'s desktop frame of the reference is not
   adopted.
5. `AdaptiveLayout` and `LayoutSize` of the reference are not copied: no screen needs its own arrangement for a size
   yet. Screens keep their readable width.
6. The tablet picture tests draw the screen inside the frame (`core:testing-ui` `TabletFrame`).

**What counts as a tablet.** `layoutClassFor` (C06): 600 dp wide or more, or shorter than 480 dp and wider than tall.
So a phone turned sideways now gets the rail too, as in the reference.

**Options considered.** The reference's `PhoneShell` and `TabletShell` as they are (rejected: they carry its side menu,
account footer and sidebar); Material's `NavigationSuiteScaffold` (rejected: another dependency and its own rules for
the class).

**Consequences.** iOS was not built. The old `AdaptiveNavigationScaffold` stays in `core:ui` (C02), now unused by
AutoPilot.

**Where applied.** `core/shell`, `core/ui`, `core/testing-ui`, `shared`, the picture tests of `feature/home`,
`feature/activity` and `feature/settings`.
