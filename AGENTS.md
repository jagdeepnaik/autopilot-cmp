# Engineering Preferences — KMP/CMP Template First

This file has three parts:

- **Part A — Core CMP instructions:** reusable coding preferences, project structure, and engineering guidelines applicable to all CMP projects using this template.
- **Part B — Platform layers, checks and docs:** the layers, the version of the reusable platform, the checks and the documentation split.
- **Part C — AutoPilot-specific instructions:** project conventions and constraints that supplement Parts A and B.

**Project standard:** every CMP project follows [the CMP project standard and migration guide](private/docs/common/01_CMP_PROJECT_STANDARD_AND_MIGRATION.md): module layout, package layout, Gradle setup, the `private/` folder, and the step-by-step migration with a reusable prompt.

**Project guides:** start at [the documentation index](private/docs/00_INDEX.md). It lists every guide in `private/docs/` by how often it is used: one-command builds, installing, debugging, the home server, the Git guide and setup.

All implementation plans, proposals, roadmaps, and project-specific planning decisions belong in `private/plans/`. Keep product requirements, phase tracking, and implementation status out of `AGENTS.md`.

# Part A — Core CMP instructions

## General architecture

- Keep shared business logic in Kotlin Multiplatform `commonMain`; isolate platform work behind small interfaces with platform implementations.
- Support Android, iOS Arm64, iOS Simulator Arm64, and Desktop/JVM (macOS, Windows, Linux) from the same shared architecture.
- Use Kotlin Multiplatform, Compose Multiplatform, Material 3, Navigation 3, Coroutines/Flow, Kotlin Serialization, Gradle Kotlin DSL, and the version catalog.
- Reuse existing core modules, UI components, Navigation 3, Koin DI, logging, networking, and persistence before adding new abstractions or dependencies.
- Do not introduce another navigation framework or duplicate existing core functionality.
- Preserve the feature-module boundary: a concrete feature may depend on core modules and an explicitly shared feature module, never another concrete feature. `core:*` modules never depend on `feature:*`, and only the app shells (`androidApp`, `desktopApp`, the iOS app) may depend on `shared`.
- Keep core modules as independent leaves. A `core:*` module may depend only on `core:common` and `core:logger`; it must not depend on another feature-specific or technical `core:*` module. If two tightly coupled core modules require each other, merge them into one core module with separate packages.
- Keep `verifyFeatureModuleBoundaries` current whenever modules are added or removed.
- Prefer incremental, compile-verified changes. Do not change unrelated core modules without explicit approval.
- Keep the Room schema at version `1` during active development; request explicit approval before introducing a migration.

## General module and package structure

Use this dependency direction. It is intentional and must not be bypassed:

```text
androidApp / desktopApp / iosApp -> shared -> feature:* -> core:common / core:logger / independent core modules
                                                   \-> feature:shared (only for genuinely cross-feature contracts)
independent core:* -> core:common and/or core:logger only
core:*      -X-> feature:*, shared or an app shell
```

The app is split the way the current Android Studio Compose Multiplatform template does it:

- `shared` is the composition root: a Kotlin Multiplatform library (`com.android.kotlin.multiplatform.library`, configured in `kotlin { androidLibrary { } }`) with every target. It owns `App`, platform `actual` factories, app-wide startup wiring, navigation assembly, the desktop window (`DesktopApp.kt`, `runDesktopApp()`), classpath resources, Compose resources (`Res` in `<app>.shared.generated.resources`), and the iOS framework `Shared`. It must not contain feature business logic.
- `androidApp` is only the Android application shell (`com.android.application`, AGP built-in Kotlin): `MainActivity`, `MainApplication` (which calls `AndroidPlatform.init` in `shared`), the manifest, launcher icons, the application ID, versions and signing.
- `desktopApp` is only the desktop shell (`org.jetbrains.kotlin.jvm` plus Compose Desktop): `main()` calling `runDesktopApp()`, and the MSI, DMG and DEB packaging with its icons and packaging hooks. Run it with `:desktopApp:run`; package with `:desktopApp:package<Release><Format>`.
- `iosApp` is the Xcode project; its build phase runs `:shared:embedAndSignAppleFrameworkForXcode` and Swift imports `Shared`.
- Keep the shells thin. Put new app code in `shared`, and expose to a shell only the small public entry point it calls.
- Keep only the standard run configurations, checked in under `.run/`: `androidApp`, `iosApp`, `desktopApp`, `desktopApp [hot] 🔥`, and `desktopApp [attach :5005]` when the project has `./dev debug`. Don't add per-machine copies, duplicates, or test, packaging or script configurations, and keep none in `.idea` (see section 7 of the CMP standard).
- Values every module needs (for example the SemVer/build/commit desktop identity and numeric package version) are computed once in the root `build.gradle.kts` and read with `rootProject.extra`.
- A `core:*` module owns a reusable technical concern; `core:ui` owns reusable design-system/UI/navigation infrastructure and `core:persistence` owns Room setup and database access. Product-specific module responsibilities belong in the relevant plan under `private/plans/`.
- Keep `core:*` modules project-agnostic, because they are reused across projects built from this template. Name their classes, objects, functions, files, constants, and theme/API types generically (for example `Palette`, `AppColors`, `AppTheme`), never after the product (`<Product>…`, `<PRODUCT>_…`). Supply product-specific values (app name, user-facing copy, brand colours, service identifiers) from `shared` or a feature through configuration or parameters.
  - Exceptions: persistence entities, DAOs, and table/column names in `core:persistence` may use domain names.
  - Already-shipped wire, storage, and platform identifiers (for example mDNS service types, protocol tags, Keystore aliases, DataStore keys, and file names) keep their values for compatibility. Rename the code symbol that holds them, and change a value only through an approved migration.
- Each concrete feature remains independent. Never import one concrete feature from another.
- `feature:shared` is for compact, stable, non-sensitive feature models/contracts genuinely consumed by two or more features. Reusable persistence interfaces and implementations belong in `core:persistence`; `feature:shared` is not a dumping ground and must not contain screen-specific UI, repositories for one feature, credentials, or platform code.
- Project structure (AutoPilot's own modules are in `autopilot/`, see Part B):

```text
shared/                     # shared app and composition root (KMP library, all targets)
  com.amc.autopilot/    # App.kt (all platforms); MainViewController.kt (iosMain)
    di/                     # AppServices: app-scoped dependency wiring (composition root)
    data/                   # app-level implementations
    platform/               # each expect (Xxx.kt) with its actuals (Xxx.android/ios/jvm.kt); AndroidPlatform
    presentation/navigation/  # AppNavHost, decorated back stacks, transitions
    presentation/shell/     # adaptive scaffold, desktop shell, sidebar
    desktop/                # jvmMain only: runDesktopApp(), title bar, toolbar, window controls
androidApp/                 # Android shell: MainActivity, MainApplication, manifest, res, signing
desktopApp/                 # desktop shell: main(), MSI/DMG/DEB packaging, app-icons/
iosApp/                     # Xcode project linking the Shared framework
core/common/                # com.amc.common: platform/, time/
core/logger/                # com.amc.logger
core/ui/                    # com.amc.ui
  components/               # reusable composables only (app bars, scaffold, list rows, toast/snackbar)
  layout/                   # LayoutClass (Phone, Tablet, Desktop) and the window-size classes
  navigation/               # route marker types (RouteTopLevel, RouteStart, RouteFlow), NavigationState, Navigator, TopLevelPager
  platform/                 # form factor and display helpers (expect/actual)
  themes/                   # AppTheme, Palette*.kt, Typography, Shape, SystemBars
  util/                     # non-composable UI helpers (formatting, user-message text)
core/network/               # connectivity/, discovery/, speed/, util/
core/shell/                 # com.amc.shell: AppDefinition (names, identifiers, look and navigation of an app), SignedInFrame
                            #   (bottom bar on phones, rail on tablets)
core/testing-ui/            # com.amc.testing.ui: the picture-test harness (JVM only)
core/persistence/           # preferences/ (the reusable stores)
autopilot/automation/       # com.amc.autopilot.automation: mouse, keyboard, front app
autopilot/localbridge/      # com.amc.autopilot.localbridge: loopback link to the Chrome extension
autopilot/network/          # com.amc.autopilot.network: the AMC HTTP contract, wire models and Ktor client (KtorAmcApi)
autopilot/navigation/       # com.amc.autopilot.navigation: TopLevel (Home, Activity, Sync, Help, Settings) and its saved-state registration
autopilot/database/         # com.amc.autopilot.database: Room (room/) and the routine Q&A files (qa/)
core/notifications/         # system notifications
core/transfer/              # socket transfer runtime (unused by AutoPilot, kept; C02)
feature/shared/             # com.amc.shared.<capability>: cross-feature contracts
feature/<name>/             # one concrete feature each (layout below)
private/                    # docs/, scripts/, reports/, data folders, plans/, signing/, secrets/, misc/ (see "Private folder")
```

- New package layout inside a concrete feature is:

```text
com.amc.<feature>/
  data/          # repository implementations, mappers; no Compose
  domain/        # models, repository interfaces, use cases, ViewModels
  ui/screens/    # composable screens only
  ui/components/ # feature-private composables only
  ui/navigation/ # Navigation 3 entry provider(s)
  ui/util/       # optional: feature-private non-composable UI helpers
```

- `components` packages hold composables only. Put formatters, text mappers, and other non-composable helpers in `util` (`com.amc.ui.util` when reused, the feature's `ui/util` otherwise), never beside composables.

- Keep existing package names where moving them is unrelated work. New shared contracts follow `com.amc.shared.<capability>`.
- Platform code belongs in `androidMain`, `iosMain`, or `jvmMain`, behind a common interface/`expect` declaration only where a common API is required. Keep platform implementations out of `commonMain`.

## Template-project cleanup and rename rules

When creating a new project from this template, perform a targeted product cleanup. Do not treat a product rename as permission to delete reusable architecture.

- First inventory each module and classify every file as **template infrastructure**, **common feature pattern**, or **old-product behavior/assets**. Review the module build files, navigation registration, platform entry points, and tests before deleting anything.
- Retain all reusable `core:*` modules and their module structure unless a module is demonstrably old-product-specific. Adapt models/DAOs carefully instead of deleting the entire infrastructure.
- Retain the common feature-module pattern even if the old feature's behavior is removed: its Gradle KMP targets, `data`/`domain`/`ui`/`navigation` package skeleton, ViewModel state/event pattern, Navigation 3 entry provider, tests, and app-shell registration. Replace old-product content inside that structure with the new app's feature, or leave a small empty-state implementation until its phase begins.
- Preserve the app in `shared` and the thin shells in `androidApp`, `desktopApp` and `iosApp`: `App`, adaptive navigation scaffold, top-app-bar/toast infrastructure, `AppNavHost`, navigation state, platform entry points, and desktop window configuration. Rename packages/resources and routes deliberately; do not delete the shell because a template screen is obsolete.
- Retain the template's foundational feature modules (including `feature:shared`, `feature:home`, and `feature:settings` where present) during cleanup. Remove or replace only old-product behavior, assets, models, repositories, and routes while preserving Gradle/KMP setup, package skeletons, ViewModels, navigation entry providers, tests, and app-shell registration.
- Retain `feature:shared` as the cross-feature contract module. Remove old-product contracts and implementations from it, then introduce the new product's shared contracts when two or more features need the same model/store/use case.
- Before deleting a feature, core API, dependency, database table, asset, or platform implementation, search all source sets, Gradle files, tests, documentation, and generated-resource references. Remove only the old-product dependency chain and update every affected registration/reference in the same change.
- Do not delete a feature merely because its old screen is product-specific. Keep or recreate its standard skeleton when the new product needs that app concern (for example Home, Sharing, Settings, History, or onboarding).
- Product-specific items that are normally safe to remove after reference checks include old brand assets, old package names, old route names, old media/content parsers, product-only repositories/DAOs/entities, legacy external-tool binaries, and documentation tied solely to the old product.
- After cleanup, verify: Gradle settings include every retained/new module; build files have no stale project dependencies; `App.kt` and `AppNavHost` register the intended top-level features; Android/iOS/JVM entry points use the new package; Room schema/database code has no stale entities; and focused JVM tests compile.
- Never delete broad directories such as `core`, `feature`, `shared`, `androidApp`, `desktopApp`, `iosApp`, or database schema folders as a shortcut. Use explicit file-level targets and retain a compileable, navigable application after each cleanup step.

## Navigation, UI, and DI

- Reuse the Navigation 3 infrastructure in `core:ui`: the route marker types, `Navigator`, `NavigationState`; AutoPilot's own top-level routes (`TopLevel`) are in `autopilot:navigation` and its `AppDefinition` (`AUTOPILOT_APP`) is in `shared`; `Navigator`, `NavigationState`, and an `AppNavHost` assembled by `shared`.
- Let each feature own its navigation entry provider. Keep top-level navigation items in `shared`.
- Screens receive ViewModels, never repositories directly. Entry providers create ViewModels and supply dependencies.
- Use Koin for new dependency-injection registrations while preserving compatible existing composition-root behavior during incremental migration.
- Do not instantiate repositories, Room databases, socket clients, or preference stores inside a screen or a ViewModel. The composition root supplies them through Koin or, during the current incremental migration, through a Navigation entry-provider ViewModel factory.
- A screen accepts a ViewModel plus UI callbacks only. It renders immutable UI state and sends user events to the ViewModel; it does not collect from repositories or perform I/O.
- A ViewModel belongs in the feature's `domain` package. It exposes one immutable `StateFlow<FeatureUiState>`, owns UI-event handling, calls use cases/repositories, maps domain errors to user-safe state, and never imports Compose UI types, Android/iOS APIs, or database entities.
- Keep ViewModel construction in the feature's `ui/navigation` entry provider. The provider receives dependencies from `AppNavHost`; it must not reach into another feature to obtain them.
- Use a repository interface in `domain` whenever storage, networking, discovery, secure storage, or a replaceable platform capability is involved. Place the production implementation in `data`, inject the interface, and use fakes in tests. Do not create a repository abstraction for pure, local one-function transformations.
- Reuse Material 3, the existing adaptive app shell, app bars, standard loading/empty/error states, toast/snackbar abstractions, and accessibility patterns.
- Build responsive desktop/mobile layouts with keyboard navigation, focus behavior, semantic labels, light theme, and dark theme.

## UI creation rules

- Follow current Google Material 3/Android adaptive-layout guidance and Apple Human Interface Guidelines. Use the existing Compose Multiplatform Material 3 theme, semantic colors, typography, spacing, navigation, interaction states, and accessibility support before inventing custom patterns.
- Use Material 3 as the shared design-system baseline. On iOS, also respect Apple conventions for navigation, safe areas, typography scaling, touch feedback, modal presentation, destructive actions, document selection, permissions, and platform terminology. Do not force an Android-specific interaction on iOS when the Apple convention is clearer or expected.
- When Material 3 and Apple HIG differ, keep shared visual tokens and feature behavior consistent, but choose the platform-native interaction model behind a small platform-specific composable/API. Examples include back navigation, modal/sheet presentation, file/document pickers, permission prompts, context menus, keyboard behavior, and lifecycle/background-state messaging.
- Never imitate iOS chrome on Android/Desktop or Android Material chrome on iOS solely for visual uniformity. Preserve the product's identity on every platform while behaving naturally on the host platform.
- Prefer a simple, flat, calm interface. Use clear page hierarchy, whitespace, dividers, section headings, and standard list rows before adding containers or visual decoration.
- Do not wrap every section, setting, or action in a `Card`. A card is justified only for a genuinely distinct, self-contained, actionable group that benefits from visual separation. Avoid nested cards, card grids for ordinary settings, excessive elevation, gradients, decorative borders, and redundant surfaces.
- Settings screens should primarily use grouped preference rows with concise labels, supporting text only when useful, switches/selection controls, and dividers. Do not render every setting as a card.
- Task-oriented screens should foreground the primary task, current status, and next action. Keep secondary diagnostics or advanced controls visually quieter and progressively disclosed.
- Use Material 3 components as intended: top app bars for page context, navigation rail/bottom navigation through the existing adaptive scaffold, `ListItem`/rows for lists, `OutlinedTextField` only for editable input, dialogs for confirmation/destructive choices, and standard progress indicators for transfer state.
- Maintain one obvious primary action per screen or section. Use filled buttons for the primary action, tonal/outlined/text buttons for secondary actions, and do not duplicate the same navigation/action in multiple prominent controls without a user-flow reason.
- Design responsively from the same composable structure: compact mobile layouts stack content; medium/expanded desktop layouts use readable maximum widths, panes, or columns only when they improve scanning. Do not make desktop a stretched phone layout or a dense dashboard by default.
- Preserve comfortable touch targets, keyboard focus order, visible focus indications, scalable text, meaningful content descriptions, contrast in light/dark themes, and state feedback for loading, empty, success, offline, and error cases.
- On iOS, honor safe-area insets, Dynamic Type, VoiceOver labels/actions, system gesture/back behavior, and the user's reduced-motion setting. Do not promise background transfer continuity beyond iOS lifecycle capabilities.
- Keep copy direct and human: state what happened, what the user can do next, and any security implication. Do not expose protocol jargon, raw exceptions, credentials, or internal implementation details in UI text.
- Use the product's primary brand color as an accent for key actions and status, not as a large background or substitute for hierarchy. Respect theme tokens instead of scattering hard-coded colors.
- Colour palettes live in `core:ui` themes, one `Palette<Name>.kt` per palette, registered in the `Palette` enum. `Palette.Default` is the standard, product-neutral palette for every project on this template; a product chooses its own default palette in its app or shared preferences, never by editing `Palette.Default`. Every palette must keep all text pairs at 4.5:1 or above in light and dark.
- Top app bar: every screen except the start destination shows a back button in the navigation-icon slot. The start destination shows the app icon in that same slot, never inline in the title, so every title starts at the same position and keeps the same gap from the icon.
- Top-level navigation on phones: the top-level destinations are pages of `TopLevelPager`, so the neighbouring destination follows the finger while swiping and the pager handles flings and settling. Swiping is enabled only at the root of the current destination's stack. Each destination keeps its own back stack, and back at the root of a non-start destination returns to the start destination. Desktop navigates with the sidebar and a fade; it does not swipe.
- Motion must feel continuous: a gesture's hand-off never pauses or steps backwards, pushes slide forward and pops slide back, and transitions stay short (about 300 ms or less). Do not draw a neighbouring screen as empty space during a gesture.
- On Android, keys for pagers, lazy lists, and saveable state must be types a `Bundle` can store (primitives or strings); use an index or string id, never a route object.
- Before introducing a reusable component, check `core:ui`. Put an app-wide pattern there only after it is used by multiple features; otherwise keep it feature-private under `ui/components`.

## Data and testing

- Keep business logic behind interfaces for repositories, crypto, time, randomness, transport/discovery, and platform services; provide fakes for tests.
- Store ordinary persistent application state in Room when querying or transactions are needed, and use platform secure storage for credentials and secrets. Encrypt sensitive persisted values when required.
- Test business logic without Room, network, Android framework, or native APIs wherever practical.
- Add common/JVM tests alongside each shared/domain change; run relevant platform builds/tests before claiming support.

## Thorough testing infrastructure

- Treat tests as part of each feature/module implementation, not as a final cleanup task. Every behavior change must add or update the narrowest useful automated test.
- Keep shared/domain tests in `src/commonTest`; use `src/jvmTest` for desktop/JVM-only behavior; use `androidUnitTest`/Android instrumentation tests and iOS tests only for behavior that genuinely requires those platforms. Do not duplicate the same pure-business test across targets.
- Prefer the testing pyramid: many fast deterministic unit tests, focused repository/integration tests, a small number of navigation/UI tests, and a minimal set of end-to-end smoke tests for critical flows.
- Unit-test ViewModels, use cases, reducers/state machines, validators, mappers, serializers, error mapping, and repository contracts using fakes. Control time, randomness, dispatchers, and external callbacks; never use arbitrary sleeps or live network calls in unit tests.
- Repository tests must verify persistence/network boundaries, mapping, transactions, cache/error behavior, and safe failure handling. Use an isolated temporary database or test database; never point tests at a developer's real app data.
- Database tests must verify DAO queries, constraints, transactions, schema generation, and migrations when migrations are approved. Keep schema exports versioned and review changes as source changes.
- Add contract tests for every common interface with meaningful platform implementations. The same expectations must run against fakes and, where practical, JVM/Android/iOS implementations.
- UI tests should verify observable user outcomes: screen state, enabled/disabled actions, empty/loading/error/success states, navigation, semantic labels, keyboard/focus behavior, and accessibility-relevant content. Do not make tests depend on incidental pixel positions, animation timing, or internal composable implementation details.
- Use stable test data builders/fixtures and descriptive test names in the form “given condition, when action, then outcome.” Kotlin/Native rejects some characters in backtick names, so tests that also compile for iOS must not use `,` `.` `:` `/` `<` `>` `[` `]` or `;` in their names. In common tests, write `@Ignore` without arguments and put the reason in a comment above it: only the JVM's `Ignore` accepts a reason string. Keep fixtures local to the module unless truly shared; never encode secrets, real user data, or machine-specific paths.
- For asynchronous `Flow`/coroutine code, use coroutine test dispatchers and deterministic collection helpers. Ensure every launched test coroutine is completed/cancelled and every resource/socket/file is closed in test teardown.
- Mark slow, platform-bound, benchmark, and end-to-end tests separately so normal local feedback remains fast. Benchmarks report measurements only; they must not be used to fabricate performance claims or fail unpredictably due to host load.
- Each module should expose focused Gradle test tasks and keep them runnable independently. Before delivery, run the smallest relevant test set plus compilation for affected targets; before a release/major phase, run the full available test suite and record unavailable platform validation honestly.
- New modules require at minimum: one compilation check, unit tests for their public/shared logic, fakes for external boundaries, and a test proving their registration/wiring is reachable where applicable.
- A test failure must be fixed, explicitly quarantined with a tracked reason, or reported as a blocker. Do not delete/disable a failing test merely to make a build pass.

## Database, secure state, and settings

- `core:persistence` is the only owner of Room database construction, entities, DAOs, schema files, and database migrations. Features depend on repository interfaces, never directly on a DAO or `AppRoomDatabase`.
- `core:persistence` also owns reusable non-sensitive preference persistence contracts (for example `PreferencesStore<T>`). Features own their typed preference models, then consume the core contract through dependency injection.
- Use official AndroidX DataStore Preferences as the production KMP backend for ordinary preference stores. Expose asynchronous `Flow` reads and suspend writes through the core contract; keep DataStore keys and storage-path details out of feature code.
- Keep preference categories separate: `PreferencesStore<T>` is only for ordinary non-sensitive data; `SecurePreferencesStore<T>` is only for secrets and must be implemented with platform secure storage. Never provide an ordinary-preferences or production in-memory fallback for the secure contract.
- Database entities live in `core:persistence`; convert them to feature/domain models in a repository implementation. Do not expose Room annotations, entities, or DAO flows through a feature's domain API.
- Persist ordinary, recoverable application state in Room when it needs history, querying, or transactional updates.
- Store credentials, private keys, and other secrets only in platform secure storage. Never put them in Room, `feature:shared`, JVM Preferences, logs, or navigation saved state.
- `feature:shared` preferences must be explicitly non-sensitive. Add a value there only when it is needed by multiple features and safe for ordinary preference storage.
- Each settings area owns a typed preference model and store interface. Do not scatter string keys across screens. Use defaults in the model, preserve unknown/absent values safely, and make changes observable through the ViewModel state.

## App startup and initialization

- `App()` is the UI composition root, not a service locator. Create each app-scoped dependency exactly once with `remember` (or retrieve it from initialized Koin), then pass it down through `AppNavHost` to feature entry providers.
- Use this startup order in `shared/.../App.kt`:
  1. Apply `AppTheme` and create the root `Surface`.
  2. Initialize app-scoped, non-UI dependencies once.
  3. Create app UI state once: top-app-bar state, toast host, navigation state, and `Navigator`.
  4. Provide app-wide UI locals and render the frame: `core:shell` `SignedInFrame` on phones and tablets, the desktop
     shell on the computer.
  5. Pass dependencies and platform callbacks into `AppNavHost`; `AppNavHost` delegates ViewModel construction to feature entry providers.
- When adding a database-backed repository, secure store, discovery service, or transfer runtime, initialize its platform implementation before the first feature uses it, expose it by interface, and keep lifecycle ownership at the app/Koin composition root. Close/cancel app-scoped resources through the appropriate platform lifecycle hook; do not recreate them on recomposition.
- Platform `actual` factories may create platform implementations, but must not embed feature UI or business rules. Android/iOS/desktop settings persistence must all implement the same common store interface before being called cross-platform.

## Private folder

`private/` holds everything about the project that isn't app source: guides, scripts, plans, project data and scratch files. Keep this layout in every project built from this template:

```text
private/
  docs/          # tracked: numbered user guides; 00_INDEX.md lists them by how often they're used
  scripts/       # tracked internal implementations: build, install, debug, VM and Git helpers; windows/ contains PowerShell support
  reports/       # tracked: dated investigation and validation reports worth keeping (YYYY-MM-DD-topic.md)
  qa/            # tracked: project question-and-answer banks and reviewed extraction exports
  plans/         # git-ignored: implementation plans, proposals, roadmaps, phase tracking
  signing/       # git-ignored: release keys and keystore.properties material; never commit
  secrets/       # git-ignored: .env files and other secrets; never commit
  misc/          # git-ignored: anything temporary or unimportant
  zynk-cmp-main/ # git-ignored: read-only reference copy of the template project
  Test/          # git-ignored: read-only reference copy of the current Android Studio CMP template
```

- **`misc/` is the default for anything temporary or unimportant:** backups, screenshots, captures, research notes, throwaway reports, scratch files, old copies and one-off helpers. Reports worth keeping go in `reports/`. It's git-ignored as a whole, so nothing in it reaches GitHub. Never make the build, the app or a tracked guide depend on a file in `misc/`; move the file to its proper folder first.
- `docs/`: number the guides `NN_TOPIC.md` by how often they're used, keep `00_INDEX.md` current, and update every link when renumbering. Link to a section with GitHub-style heading links (`[text](#heading-text)`, or `file.md#heading-text` for another guide): lowercase, punctuation dropped, spaces as hyphens. Keep a long guide in one file with an "On this page" list. In Android Studio, Cmd+Click a link in the editor to follow it; the Markdown preview follows `#` links only when the IDE runs on JetBrains Runtime with JCEF (see `private/docs/common/02_GIT_GUIDE.md`).
- `dev` at the project root is the single user-facing project command. `private/scripts/` is tracked because the build machines pull its internal implementations from Git; Gradle and Windows builds also invoke `private/scripts/windows/` PowerShell support files directly.
- Split tracked guides into `private/docs/common/` (reusable conventions and tutorials), `private/docs/foundation/` (platform layers) and `private/docs/autopilot/` (app-specific commands, machines and features). Keep a `00_INDEX.md` in each group and the main index at `private/docs/00_INDEX.md`. Root `dev` follows the action-first command standard in the common CMP guide; document supported target differences in the project command reference.
- Guide numbering: reserve `01–19` for common guides and `20` onward for project guides; `00_INDEX.md` is the index exception. Classify reusable setup, installation, debugging and troubleshooting procedures as common; keep actual product behavior, machine workflows and test evidence in project. Identify project-specific worked examples explicitly in common guides. Renumber incoming links and command error references together whenever guides move.
- Guide filenames use uppercase words separated by underscores: `NN_TOPIC_NAME.md`; keep the title number consistent. Classify by the guide's main purpose. Named-app extraction findings and QA import procedures belong in project even when their tools are reusable (for example AutoPilot's Seagull Assistant extraction guide). A generic tutorial belongs in common. Preserve useful content during moves; dated reports stay in `private/reports/`, temporary files in `private/misc/`.
- For every documentation move or rename, update the main and group indexes, relative source links, heading links, README, AGENTS.md, script help/error references and other tracked references together. Verify local targets/anchors, scan for stale paths and numbering, and run a diff check. Check documented commands against their implementation; do not present historical evidence as current live validation. Follow the private-folder and documentation rules in section 6.1 of the common CMP migration guide.
- `plans/` follows the planning rule at the top of this file, and stays local.
- Keep a data folder only for data that's part of the project. Put temporary exports and captures of it in `misc/`.
- Don't add other top-level folders under `private/` without a reason. When unsure, use `misc/`.
- Remote build machines (laptops, servers, VMs) build only from Git: commit and push on the Mac, pull on the machine, then build. Never copy source files to a build machine directly.

## Release builds and private files

- Keep plans in `private/plans/`, temporary and personal files in the git-ignored `private/misc/`, and signing material in the git-ignored `private/signing/` (see "Private folder"). Never commit keystores, `keystore.properties`, or passwords.
- Android release signing reads a git-ignored `keystore.properties` at the project root (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Without it the release build is unsigned, so CI still builds. Generate a dedicated key per app with a random password and long validity, and keep an off-machine backup: losing it blocks app updates.
- Build Android, Apple Silicon macOS, and iOS releases locally on the Mac. CI builds only what the Mac cannot (Windows first; Linux and Intel macOS when needed), and runs only when asked.
- A packaged macOS app that uses the local network must declare `NSLocalNetworkUsageDescription` and its Bonjour service types (`NSBonjourServices`) in the Info.plist; otherwise macOS blocks discovery in the packaged app even though IDE runs work.

## Delivery process

- Inspect and propose architecture before major implementation phases; wait for approval when requested.
- Add focused tests for domain rules, security, input validation, cancellation, recovery, data integrity, and platform interoperability as applicable to each feature.
- Use Material 3 and the existing adaptive UI system.
- Keep the app name configurable.
- Show changed-file ownership and test/build evidence in each delivery summary.

# Part B — Platform layers, checks and docs

- **Formatting:** ktlint through Spotless, settings in `.editorconfig`; `./dev format` rewrites and `./dev check` refuses
  unformatted code ([C12](private/docs/decisions/C12_FORMATTING_WITH_SPOTLESS_AND_KTLINT.md)).
- **Checks** (`./dev check`): formatting, detekt (baseline `detekt-baseline.xml`, only shrinks; written
  again once, for the reformat, [C12](private/docs/decisions/C12_FORMATTING_WITH_SPOTLESS_AND_KTLINT.md);
  [C08](private/docs/decisions/C08_DETEKT_WITH_A_BASELINE.md)), layers, product words in `core/`, platform version, shipped Android component names, layout class, feature packages, Room schema hashes and the docs standard. `./dev shots` runs the picture tests and `./dev security code` the secret, code and library scans ([C07](private/docs/decisions/C07_STRUCTURE_CHECKS_AND_CODE_SECURITY.md), [C09](private/docs/decisions/C09_DEPENDENCY_LOCKFILES_AND_LIBRARY_SCAN.md); `./dev security locks` after changing a library).
- **Layers** ([guide](private/docs/foundation/01_MODULE_LAYERS.md)): `shells -> shared -> feature:* -> autopilot:* -> foundation:* -> core:*`. `core/` never names the product; `autopilot/` holds the app's own reusable-by-no-one code (`automation`, `localbridge`, `database`); there is no `foundation/` yet ([C01](private/docs/decisions/C01_PLATFORM_LAYOUT_WITHOUT_FOUNDATION.md)). Pieces deliberately not moved yet are listed in [C03](private/docs/decisions/C03_APP_LAYER_AND_DEFERRED_PIECES.md).
- **Build set-up** lives in `build-logic/` (`amc.kmp-base`, `amc.kmp-library`, `amc.feature`, `amc.android-app`, `amc.desktop-app`); a module's build file keeps only its namespace, framework name and own dependencies.
- **Code packages** are `com.amc.*`; shipped identifiers keep their values ([C04](private/docs/decisions/C04_CODE_PACKAGES_AND_SHIPPED_IDENTIFIERS.md)).
- **Platform version:** `core/VERSION`, `CHANGELOG_PLATFORM.md`, tag `platform-vX.Y.Z` ([guide](private/docs/foundation/02_PLATFORM_VERSION_AND_TAGS.md)). Change the platform only with a line in `CHANGELOG_PLATFORM.md`.
- **Checks:** `./dev check` runs the format check, detekt, the layer check, the product-word check for `core/` (baseline only shrinks), the platform version, the docs standard, links, generated indexes and the docs word baseline. Proofs for structure-only work: `python3 private/scripts/test_counts.py`, `private/scripts/apk_badging.sh` and the Room `identityHash` values in `autopilot/database/schemas/`.
- **Docs** are split by layer: `private/docs/common/`, `foundation/`, `autopilot/`, `decisions/` and the read-only `shared/`. Every page has `**Type:** … · **Layer:** … · **Checked:** <date>`, then `## Overview` and `## Technical`. Indexes are generated by `private/scripts/generate_doc_indexes.py`.

# Part C — AutoPilot-specific instructions

## Project conventions

- AutoPilot is a desktop automation app, built with Kotlin and Compose Multiplatform. It has two kinds of work:
  - **Routines** click for the user in any app: click, multi-point click, and scroll-and-click.
  - **Course routines** work through Sagar Mein Yog and DGS e-learning courses in Chrome, through the bundled Chrome extension.

  macOS and Windows are the supported platforms, and a Linux DEB is built. Android and iOS build and run, but show "Desktop only for now". Priorities, in order: the user stays in control of every automation, privacy, correctness of saved progress and answers, reliability, maintainability, UX. [How AutoPilot works](private/docs/autopilot/30_HOW_AUTOPILOT_WORKS.md) explains the design; update it when the design changes.
- **No backend, analytics or telemetry; one opt-in outside connection.** The app and the extension talk to each other only over loopback, through `core:localbridge`: `127.0.0.1:47613`, accepting only the origin `chrome-extension://ebilomdffnbhihdfgkeienfcbceomkap`. These values are `BROWSER_LINK_PORT`, `BROWSER_EXTENSION_ORIGIN` and `BROWSER_EXTENSION_ID` in `shared` `platform/BrowserExtension.kt`, and the extension manifest's key fixes that ID. Never widen the extension's host permissions or the trusted origin.
  - The only outside connection is **AMC Q&A sync** (owner-approved 28 November 2026): the desktop app, after the user signs in to AMC in Settings, talks over HTTPS to the configured AMC URL only (`amcUrl` in `gradle/libs.versions.toml`, default `https://amc.naikio.in`). It downloads approved Q&A entries and uploads the answers the user confirmed. Nothing else leaves the computer: no course progress, routines, history, course-site accounts, page addresses or page text. The contract is [the Q&A sync API](private/docs/shared/01_QA_SYNC_API.md) (generated from the AMC hub; change it there first).
  - Sync is opt-in and offline-first: nothing happens on the network until sign-in, failures never pause a routine, and course automation still uses exact matches only. The refresh token lives only in platform secure storage (`SystemSecurePreferencesStore`: macOS Keychain, Windows DPAPI, Linux Secret Service), the access token only in memory; the password is never stored; none of them is logged. Never add another outside connection, and never send more than the contract allows.
  - The same AMC connection also carries **routine run logs** and the **update check** (owner-approved 28 November 2026; contract: [diagnostics and downloads](private/docs/shared/02_DIAGNOSTICS_AND_DOWNLOADS_API.md)). Every routine run is written, always on, to `~/.autopilot/logs/runs/<YYYY-MM-DD>/<runId>.jsonl` (kept 30 days) and, only while signed in, uploaded as sanitised JSON (`POST /api/diagnostics/runs`). `RunLogSanitizer` (`feature:shared`) enforces the privacy table when each line is written: steps, decisions, timings, video and page state, message types and sizes, labels up to 40 characters, `questionKey`s and safe one-line errors only; never URLs, titles, page/question/option/answer text, typed values, tokens, course-site account names or user paths. The only download is the public update check (`GET /api/app/<platform>`, desktop and Android, no sign-in), which returns version numbers and a download-page link: nothing else is downloaded, and installers are never fetched or run by the app.
  - The same connection carries **live assessments** (owner-approved 2 December 2026; contract: [live assessments](private/docs/shared/09_LIVE_ASSESSMENT_API.md)), only while an SMY run with "Answer and monitor remotely" on is at an assessment: the person's profile name, the module, and each assessment question with its options and the chosen answer, to the phones of the same AMC account, kept 7 days. Nothing else of the page is sent. An answer from a phone is used only for that very question, with one of its options, while nobody chose one in Chrome; AutoPilot never guesses. Never add a push service or another connection for it without the owner's approval.
  - The same connection carries **accounts and machines** (contract: [accounts and machines](private/docs/shared/03_ACCOUNTS_AND_MACHINES_API.md)). Sign-in also sends `machineId`, the SHA-256 of `"autopilot-machine-v1:"` plus the computer's own identifier (macOS IOPlatformUUID, Windows MachineGuid, Linux `/etc/machine-id`, Android ANDROID_ID), and `platform`; only the hash leaves the computer, and neither is ever logged or shown. **Open AMC** fetches a one-time browser link and opens it only in the default browser, only on the AMC site itself; it is never logged, shown or kept. Temporary passwords (a must-change sign-in, or the admin's create and reset) are never stored or logged; a temporary password the admin creates is shown once. The admin pages (Accounts, Machines) appear only for the `admin` role, live in `feature:settings` and reach AMC only through the `AmcAdmin` contract in `feature:shared`; admin writes are never retried automatically.
- **Modules in use:**
  - `autopilot:automation` is the only code that touches the mouse, keyboard state, the front app and the Accessibility permission.
  - `autopilot:localbridge`, `autopilot:network`, `autopilot:navigation`, `autopilot:database`, `core:common`, `core:logger`, `core:persistence` and `core:ui` are also used.
  - `feature:home` holds the Routines page, the routine editor, the runners and course automation. `feature:activity` holds history and the live log, `feature:settings` holds settings, and `feature:shared` holds the cross-feature contracts.

  `core:network`, `core:notifications` and `core:transfer` are inherited template modules that AutoPilot doesn't use; don't wire them into features. The shared core modules are reused across projects: change them only with explicit approval, and keep them product-neutral.
- **Navigation:**
  - The top-level destinations are Routines (`RouteTopLevel.Home`, the start destination), Activity and Settings.
  - The desktop app uses `DesktopShell`: a toolbar with the page header (no routine controls; owner decision, 2 December 2026), a sidebar, a page panel and a status bar. Starting a routine opens the **Running routine** screen.
  - Cross-feature navigation uses `RouteFlow` keys (the marker type is in `core:ui`; each feature declares its own); a feature never imports another concrete feature.
- **UI:**
  - It follows the Zynk template's design system in `core:ui`: palettes, `core:shell` `SignedInFrame`, `TopLevelPager`, `TopAppBarState`, toasts, and the shared rows. Reuse those before writing new components.
  - `Palette.Default` is AutoPilot's default palette (`DEFAULT_COLOR_PALETTE` in `feature:shared`).
- **App data** lives in `~/.autopilot/` (`%USERPROFILE%\.autopilot\` on Windows), owned by `DesktopDataPaths`:
  - `settings/`, `routines/` and `history/` hold DataStore files.
  - `databases/autopilot.db` is the Room database (`AppRoomDatabase`) with saved course progress. On its first open it imports the older `course-progress.db`, which is kept as a backup.
  - `databases/qa/` holds the routine Q&A databases (the only Q&A store; the app never creates or reads `answer-banks/`, and leaves an old one untouched), `extensions/chrome/` and `extensions/firefox/` the unpacked extension for Chrome and Edge, and for Firefox, and `logs/` the logs (`logs/runs/` the routine run logs, with a `<runId>.sent`, `.rejected` or `.unreadable` marker once uploaded or set aside). On Windows, `secure/` holds the DPAPI-encrypted AMC session (macOS and Linux use the system keychain instead).

  Installers and updates never touch this folder. A move between paths renames files, never overwrites an existing one. These databases hold real user progress: never delete or reset them as a shortcut. Schema changes follow Part A's version-1 rule, and dropping data needs the owner's explicit approval.
- **Answer banks:**
  - **SQLite only, no JSON** (owner decision, 29 November 2026; the Q&A sync contract's rule). The app reads and writes Q&A only in its routine SQLite files. It never creates, reads or imports a JSON answer bank, never creates `~/.autopilot/answer-banks`, and never reads or deletes one left by an older version. No in-memory JSON round-trips for Q&A either: banks are built with `CourseAnswerBank.of`. Never add a JSON import, export or fallback for Q&A.
  - A bank name is a plain name, never a file name (the contract's `^[a-z0-9]+(-[a-z0-9]+)*-v[0-9]+$`): `sagarmeinyog-v1`, `oceantg-v1`, `olp-apk-01-v1` … `olp-apk-06-v1`, `olp-apk-multi-answer-reference-v1`, `ces-qa-v1`, reserved `dgs-elearning-v1`. `QuestionAnswerBankNames` (`core:persistence`) holds the contract's old → new table and rule; every place that receives a name from storage, a routine file or AMC maps it through `current`. Routine options pick a bank from the names in the routine's database; a name is never typed. Routines store it under their shipped key `answerBankFile`.
  - **No Q&A file ships with the app** (owner decision, 29 November 2026): all Q&A lives on AMC for signed-in users. `shared/src/jvmMain/resources/` holds no database, and nothing seeds, merges or checks a bundled file. The project's audit sources remain in `private/qa/` (JSON/CSV/extraction exports, read only by the build script). `python3 private/scripts/build_qa_database.py` is a developer tool: it builds `private/qa/smy.db`, `olp.db`, `seagull.db` and `marinesamraj.db` with plain bank names, which AMC imports with `npm run qa:import`; `QaImportSourceKeysTest` (`shared`) checks their keys. Never copy them into the app's resources.
  - **First download.** A new installation has no `~/.autopilot/databases/qa/<routine>.db`. Right after the first AMC sign-in (desktop only), Settings shows one dialog listing the four banks with approximate entry counts (`GET /api/qa/banks`, or the built-in `QaBanks` counts) and offers **Download now** or **Later**; the choice is stored in settings (`AppPreferences.qaDownload`: `NotAsked`, `Accepted`, `Later`), and accepting is consent for ongoing Q&A sync. **Later** leaves **Download Q&A databases** in Settings → AMC sync. The download (`AmcSyncEngine.downloadQaDatabases`) creates each missing file empty in the current schema (`QuestionAnswerSchema.create`, written to a temporary file and moved into place), then fills it from the entries feed from revision 0 in pages of 1,000 (the contract's largest), one transaction per page with its cursor; progress (databases ready, entries so far) shows in Settings, and Cancel or a failure leaves a consistent partial file that the next download continues. An installation that already has its files downloads nothing and counts as consented.
  - **"Downloaded" is `metadata.qa_source`** in each routine file (`QuestionAnswerOrigin`): `cosmos` (the value's shipped name) for a file the first download created, usable by course routines only once `cosmos_download_complete = '1'` (written with the last page); `bundled-legacy` for a file an earlier version seeded from its bundle (written the first time this version opens a file without `qa_source`), always usable, signed in or not. No file means not downloaded. Course routines (Sagar Mein Yog, OLP, Seagull, MarineSamraj; DGS uses no bank) refuse to start without a usable file for their bank, with "Sign in to AMC and download the Q&A databases first (Settings → AMC sync)." and a button that opens Settings; click and scroll routines are unaffected. Normal sync touches only usable files. Never delete, replace or re-create an existing file to "download again".
  - On desktop, the app reads and writes `~/.autopilot/databases/qa/<routine>.db` through `core:persistence`. AMC entries and learned answers therefore stay together, while the audit sources in `private/qa/` remain unchanged. Each learned or reviewed answer has its source and timestamps in its routine database. Routine files are schema version 5 (`PRAGMA user_version`; version 4 repairs keys to `QuestionAnswerText`'s rule, which the build script reproduces with Python `lower()`, never `casefold()`; version 5 renames old file-name banks to plain names in `qa_questions` and `qa_authoritative`): `QuestionAnswerSchema` upgrades older user files in place, in one transaction, after writing a `<file>.before-v<version>.bak` copy. AMC entries are stored with `source = 'compass'` (the routine files' already-shipped storage value and `compass_*` columns, kept for compatibility; changing them needs an approved schema migration) under their own `bankName`/`module`/`questionKey`; AMC is the source of truth for every approved entry (owner decision, 28 November 2026; the `authoritative` flag is still parsed but changes nothing): its answers replace every local answer for that identity (bundled, learned, earlier AMC rows) and the question is recorded in `qa_authoritative`, so no automatic save brings the local answer back; local answers are used only for questions AMC lacks. A user's confirmed answer that disagrees stays in use for the entry's current revision and is uploaded; a newer revision replaces it. A retired entry removes only AMC rows, leaving the question empty rather than restoring the bundled answer. Files synced under the earlier rule have their sync cursor cleared once (`amc_owns_entries`), so every entry is downloaded again. Only learned answers with `confirmed_at` (the user's "Save and continue" or post-attempt review) are uploaded.
- **The Chrome extension's source** is `shared/src/jvmMain/resources/chrome-extension/`. Raise the manifest version when it changes. The app writes it to `~/.autopilot/extensions/chrome/` at every start; the user reloads it in Chrome.

## Automation safety and privacy

- The user can always stop a run with a hot key or Stop, from any app. "Only in one app" pauses clicking whenever another app is in front.
- Course automation never guesses:
  - No fuzzy matching, AI calls or invented answers.
  - An unknown question, a changed option set or a missing answer pauses the run, alerts the user, and shows the question.
  - Assessment starts and submissions need approval, except in **Automatic** mode, which the user authorises when starting the run.
  - A failed attempt is retried only when the user explicitly chooses to.
- The extension's own page clicks need a key press, except for the documented video play button.
- From a page, the app receives only what it needs: a target's label (up to 40 characters), page and video state, and change hashes. It never receives page text in general, page addresses, passwords or anything typed. Logs and history never contain screen contents or form data.
- Copy is direct and human. It says what happened and what to do next, and never shows raw exceptions.

## Desktop distribution

- **Release and publish every change.** Every app change is committed after the formatter, checks and tests pass, with a line under `## [Unreleased]` in `CHANGELOG.md`. Then it is released with `./dev version patch|minor|major` (it needs a clean tree: hide other people's files with `.git/info/exclude`, never delete them), which builds and publishes with `./dev publish`. Afterwards check the server listing (`https://amc.naikio.in/api/app/<platform>`: the new version, the release commit, no uncommitted changes) and report the result as `1.1.1 (171)`. Never edit the version by hand, never skip the release, never publish without uploading, and never print signing keys or passwords. Deploying to any other system needs the owner's go-ahead.
- `./dev publish` builds from the pushed release commit only: the DMG and APK on this Mac, the MSI on Legion, the DEB on Legion's x86-64 Debian VM (`legion-linux`, SSH host `home-legion-debian1`), or on the home server when that VM can't build or hand it over (`home-server`, low priority; otherwise the home server only serves `/srv/sites/amc/downloads/autopilot/`). A platform that fails is reported and left out. It writes `manifest.json` atomically with full 64-character SHA-256s and real sizes, keeps only the newest version folder (and lists no previous releases), and ends by checking `GET /api/app/<platform>` and printing `Published <version> (<build>)`. `--dry-run` builds and changes nothing remote.
- Each product keeps its own version: AutoPilot, AMC and any other project never need the same number and are never bumped to match one another, because each gets its own fixes and upgrades. Choose the release type only from that product's own changes; a shared contract change is released by each side at the level its own change needs.
- Versioning follows Semantic Versioning plus build identity. `gradle/libs.versions.toml` stores the release version as `MAJOR.MINOR.PATCH` (for example `1.1.0`). The visible version (desktop and phones) is `<release> (<git commit count>)`, for example `1.1.0 (105)`; the commit is not shown (owner request, 5 December 2026). The technical SemVer identity is `<release>+build.<count>.g<short commit>`, for example `1.1.0+build.105.ga542753`. The build number identifies the build sequence; the commit SHA identifies the exact source commit.
- Installer metadata is separate and numeric because MSI/DMG/DEB packaging cannot use SemVer build metadata. It is generated as `<major>.<minor>.<build number>` (for example `1.1.105`) so Windows can detect a newer MSI and upgrade in place. Android's `versionCode` is the same build number (the Git commit count, read in `androidApp/build.gradle.kts`; the catalog's `versionCode` is only the fallback outside a Git checkout), so each APK installs over the one before. The app About screen and status bar use the compact visible version; the full SemVer identity is available to diagnostics.
- Release a deliberate SemVer change with \`./dev version patch\`, \`./dev version minor\`, or \`./dev version major\`. It requires a clean, current \`main\`, updates \`versionName\`, creates one \`Release <version>\` commit and annotated \`v<version>\` tag, then pushes both. Never infer a release type automatically from ordinary commit messages.
- Building the same Git commit twice must produce the same version identity. Never build remote machines from uncommitted or copied source; push the Mac commit, pull it on the target, then build.
- Use the newest LTS release of every tool (the newest stable where there is no LTS line). The build JDK is JDK 25 LTS (Microsoft build), pinned for every machine in `gradle/gradle-daemon-jvm.properties`; Gradle is 9.9.3; AGP stays at the version Android Studio bundles. Record any held-back version and its reason in the common CMP guide, section 5.1.
- Keep these unchanged, or installed apps stop updating in place: the MSI `upgradeUuid` (`bcdbe1a6-ef5a-4214-a3b6-021a08293966`), `packageName` `AutoPilot`, and the macOS `bundleID` `com.jagdeep.autopilot`.
- Keep the Windows Smart App Control fixes in `desktopApp/build.gradle.kts`, until a trusted code-signing certificate is in place:
  - the runtime image's native files replaced with the JDK's signed copies
  - the signed `javaw.exe` launcher for both shortcuts
  - jpackage's unsigned `JpCaDll` removed from the MSI

  See [the installer fix guide](private/docs/common/08_FIX_WINDOWS_INSTALLER.md).
- Build and install with `./dev` (for example `run legion`, `run mac`, `run all`). Legion, the home server and the VMs build only from Git; `dev` pushes and pulls first.

## Testing and validation

- Add focused tests for every ViewModel state change, routine timing and stop condition, course decision (answer matching, pauses, approvals, saved progress), answer-bank validation, extension messages, and data-path moves.
- Browser and live tests are in `shared` `integration/`. Live tests against real sites run only when asked.
- Claim platform support only with recorded evidence. Build iOS with `DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer` (the system default points at the Command Line Tools).

## Project documentation

- Keep plans, proposals, roadmaps, phase tracking, and implementation status in `private/plans/`; follow Part A's "Private folder" layout for the rest of `private/`. Part C contains durable project instructions and links, not the plans themselves.
- [The documentation index](private/docs/00_INDEX.md) is the entry point to every guide in `private/docs/`. Keep it current whenever a guide is added, renamed or renumbered.
- `private/zynk-cmp-main/` is a read-only reference copy of the Zynk template project, and `private/Test/` of the current Android Studio CMP template (both git-ignored). Use them to match patterns; never edit them or depend on them from the build.
