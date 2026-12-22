# 40 — How the Chrome Extension Works

**Type:** explanation · **Layer:** autopilot · **Checked:** 2026-12-22

## Overview

This page explains how AutoPilot controls Chrome through its extension. It covers how the unpacked extension is installed and updated, how messages travel between Kotlin and JavaScript, and what each extension-related file does. Read it when you need to understand or change how the app and the browser talk to each other.

## Technical

This guide explains how AutoPilot controls Chrome, how the unpacked extension is installed and updated, how messages travel between Kotlin and JavaScript, and what each extension-related file does.

## On this page

- [What the extension is](#what-the-extension-is)
- [The complete control path](#the-complete-control-path)
- [The local bridge](#the-local-bridge)
- [How the extension is installed and updated](#how-the-extension-is-installed-and-updated)
- [The shared scroll-and-click channel](#the-shared-scroll-and-click-channel)
- [Sagar Mein Yog course automation](#sagar-mein-yog-course-automation)
- [DGS e-learning automation](#dgs-e-learning-automation)
- [How a course action is authorized](#how-a-course-action-is-authorized)
- [How snapshots and actions are correlated](#how-snapshots-and-actions-are-correlated)
- [Safety and privacy boundaries](#safety-and-privacy-boundaries)
- [Troubleshooting](#troubleshooting)
- [Code map](#code-map)

## What the extension is

AutoPilot is a desktop Kotlin/Compose application. Chrome cannot be controlled directly by a desktop application, and a normal web page cannot safely read or click every page element on another site. The unpacked Chrome extension is the small, local helper between the two:

```text
AutoPilot desktop app
        │
        │  HTTP long-polling on 127.0.0.1:47613
        ▼
Chrome extension service worker
        │
        │  chrome.tabs / chrome.runtime messages
        ▼
Content script in the active tab and its frames
        │
        ▼
The visible page, video player or course control
```

The extension does not contain the routine decision-making logic. Kotlin decides what should happen next. JavaScript inventories the page, performs the narrowly authorized action, and reports what actually happened.

There are three related channels in the same extension:

1. The shared scroll-and-click channel for generic pages.
2. The Sagar Mein Yog channel for course videos, quizzes, assessments and certificates.
3. The DGS E-Learning channel for the DGS e-book and video player.

## The complete control path

### 1. AutoPilot starts the local bridge

The desktop app creates a loopback-only HTTP bridge on port `47613`. The bridge exposes two endpoints:

```text
GET  http://127.0.0.1:47613/state?after=<version>
POST http://127.0.0.1:47613/event
```

`/state` is the command path. The extension asks for the latest JSON command and waits if nothing has changed. `/event` is the report path. The extension posts page state, clicks, snapshots and connection events back to Kotlin.

### 2. The app publishes a command

`PageController.publish()` creates a `HelperCommand` and serializes it as one JSON value. It contains the common state plus an optional command for one specialized channel:

- `autoRun`, `scrolling`, `pixelsPerSecond`, `watchVideos` and `clickText` for the generic helper.
- `courseAutomation` for Sagar Mein Yog.
- `dgs` for DGS E-Learning.

When no Chrome routine is running, `enabled` is false and the extension only remains connected enough to recover when a routine starts. When a routine stops, the app publishes a disabled command and clears the active session.

### 3. The service worker receives the command

`background.js` continuously long-polls `/state`. It stores the latest command in `command`, resets request counters when the app restarts, and passes the relevant part of the command to the content script through `chrome.runtime.sendMessage`.

The service worker also receives `tick` messages from content scripts. It decides whether the sender is the active tab, combines state from all frames, reports page changes, and returns instructions such as:

```text
scrolling: true/false
autoRun: true/false
watchVideos: true/false
clickText: one requested label or null
```

### 4. A content script inventories the page

Content scripts run in the page and its iframes. They can inspect the DOM available to that frame, find visible controls and videos, and perform only the action returned by the service worker.

The scripts never decide which course or assessment should be run. They report facts such as “this button exists”, “this video is playing”, “this quiz question has these options”, or “the certificate download button is visible”. Kotlin makes the next decision.

### 5. The result returns to Kotlin

The service worker posts an event to `/event`. `PageController.onMessage()` decodes it and forwards it to the appropriate runner:

- generic `page`, `found`, `textClicked` and `extensionVersion` events update the ordinary page helper;
- `courseChunk` events are reassembled into a `CourseSnapshot` and processed by `CourseAutomationSession` and `CourseProgressSession`;
- `courseAction` acknowledges whether a requested course action was accepted;
- DGS events are passed to `DgsSession` and `DgsStudyCoordinator`.

The Kotlin runner then publishes the next command. This repeats until the routine completes, pauses for the user, fails safely, or is stopped.

## The local bridge

The bridge is defined by [`LocalBridge.kt`](../../../autopilot/localbridge/src/commonMain/kotlin/com/amc/autopilot/localbridge/LocalBridge.kt) and implemented for desktop by [`LocalBridge.jvm.kt`](../../../autopilot/localbridge/src/jvmMain/kotlin/com/amc/autopilot/localbridge/LocalBridge.jvm.kt).

### Long polling

The bridge stores:

- the latest state JSON;
- a monotonically increasing state version;
- the time of the last extension request;
- the number of waiting polls.

When the extension requests `/state?after=12` and the current version is still `12`, the server waits up to 20 seconds. Publishing a new command increments the version and wakes the request immediately. This avoids fast polling while keeping a new click or assessment action responsive.

### Connection status

The app considers the extension connected while a poll is waiting or for a short grace period after an event. The UI therefore shows a connection that reflects recent extension activity, not a permanent socket that can become stale.

### Origin and request checks

The bridge binds to the loopback address, not the network interface. It accepts either:

- the configured local extension origin; or
- Chrome's extension request headers (`Sec-Fetch-Site: none` and `Sec-Fetch-Mode: cors`) when Chrome omits `Origin` for an extension host permission request.

Normal web pages cannot forge the required browser-controlled headers. Requests that fail the check receive `403`. Events are limited to 16 KiB at the HTTP boundary.

Android and iOS use `UnsupportedLocalBridge`; this Chrome desktop bridge is a JVM desktop capability.

## How the extension is installed and updated

The source files are bundled under [`shared/src/jvmMain/resources/chrome-extension`](../../../shared/src/jvmMain/resources/chrome-extension).

[`BrowserExtension.jvm.kt`](../../../shared/src/jvmMain/kotlin/com/amc/autopilot/platform/BrowserExtension.jvm.kt) does the following:

1. Reads the bundled manifest version for the Settings connection status.
2. Copies the extension to the user's AutoPilot data directory.
3. Compares bytes before writing, so unchanged files are not rewritten.
4. Writes `manifest.json` last, so an interrupted update does not leave a new version marker with old code.
5. Runs the sync at desktop startup in the background.
6. Opens the folder when the user chooses the extension-folder action.

The manifest currently grants only the permissions needed by the extension:

- `alarms` keeps the service worker recoverable;
- `notifications` shows the 5-second "bringing the course to the front" notice (1.17.0);
- `debugger` supports the controlled DGS/native-click path only, never Sagar Mein Yog;
- `scripting` puts `course-automation.js` back into an open sagarmeinyog.com tab whose copy was cut off by an extension reload or update (only that file, only that site);
- `http://127.0.0.1:47613/*` permits the local bridge calls, and `https://sagarmeinyog.com/*` the course tab.

The extension shows AutoPilot's icon (`icon-16/32/48/128.png`, from the desktop app icon) in the browser toolbar and
on the extensions page.

**Firefox (1.17.0).** The app also writes a Firefox copy to `firefox/` inside the extension folder (Chrome ignores
it), for Firefox 128 or later. It has the same files and its own manifest (`firefoxManifest`): the background files
under `background.scripts` (Firefox has no extension service workers), the add-on id `page-helper@autopilot.local`, and
no `key` or `debugger`, so DGS (which needs the debugger) stays Chrome-only. Chrome's manifest has none of the Firefox
keys, because Chrome warns about `background.scripts` in Manifest V3. `background.js` only calls `importScripts` where
it exists. Load it from `about:debugging` → This Firefox → Load Temporary Add-on, choosing `firefox/manifest.json` in
the extension folder; Firefox removes a temporary add-on when it quits, so a
permanent install needs the add-on signed by Mozilla. Microsoft Edge loads the folder like Chrome (`edge://extensions`,
Developer mode, Load unpacked). Internet Explorer has no extensions and is retired, so it can't be supported.

The content scripts use page matches, but each specialized script performs its own origin and frame checks before doing work. After an app update, reload **AutoPilot Page Helper** from `chrome://extensions` so Chrome loads the changed unpacked files.

## The shared scroll-and-click channel

### `content.js`

[`content.js`](../../../shared/src/jvmMain/resources/chrome-extension/content.js) is injected into every matching page and frame. It:

- finds the largest usable scroll container;
- reports a compact page signature made from hashes, dimensions and lengths rather than page text;
- reports whether the active frame is at the bottom;
- finds visible, enabled clickable controls;
- clicks a requested text label once per request;
- observes videos in view;
- starts ordinary videos when the routine's “watch videos” option is enabled;
- waits for a video to really finish before scrolling onward;
- avoids looping, silent autoplay decoration and live streams;
- never seeks a video or changes its duration;
- leaves a video paused when the user pauses it;
- resets its state when the helper is disabled.

The script sends a `tick` every 700 ms while active and less frequently while idle. It uses `IntersectionObserver` to remember videos that were reached, so a fast layout change cannot silently skip one.

### `background.js`

**Each Chrome profile is its own browser (1.19.0, owner request, 4 December 2026).** On first start Page Helper makes
a random `browserId` and keeps it in `chrome.storage.local` (the `storage` permission), so every Chrome profile has its
own. It sends it on every poll (`GET /state?after=N&browser=…`) and adds `browser` to every event (`withBrowser`). The
app's bridge answers a named browser with the state published for it (`LocalBridge.publishTo`), or else the shared
state, so an older Page Helper without an id keeps working as the one browser. `LocalBridge.browsers` lists the named
browsers polling now; `BrowserDirectory` names each "Browser N" the first time (saved in `AppPreferences.browserNames`)
and notes the course user its page showed. Help lists them and lets the person rename one.

**Every routine in the background (1.18.0, owner request, 3 December 2026).** DGS, OLP, MarineSamraj and scroll and
click each bind the tab selected when the run starts, then follow that tab whether or not it is in front.
`keepTabAwake(key, tabId, type)` sends the routine's wake message (`dgsWake`, `oceanWake`, `marineSamrajWake`,
`scrollWake`) to every frame of the bound tab each second, because Chrome slows a hidden tab's own timers, and turns
off auto-discard for the run. Scroll and click scrolls on a timer when the tab is hidden (no animation frames there)
and reports `focused` only when its tab is the selected tab of the Chrome window in front. Before a click at a picked
screen spot the app raises `frontRequest`; `bringTabToFront` shows a 5-second notice, then selects the tab and focuses
its window, and reports `pageFront`. Button-text steps click inside the page and need no front.

[`background.js`](../../../shared/src/jvmMain/resources/chrome-extension/background.js) is the Manifest V3 service worker for the shared channel. It:

- long-polls the app;
- tracks the active tab and fresh frame reports;
- selects the largest scrollable frame;
- combines video state across frames;
- reports page changes only when the compact state changes;
- sends one requested text click to the best matching frame;
- reports focus changes immediately;
- keeps the service worker alive with a timer and an alarm;
- loads the course and DGS background channels.

The service worker does not use a broad “click anything” command. A text click has a monotonically increasing `clickRequest`; the same request cannot be executed twice.

## Sagar Mein Yog course automation

The Sagar channel is split deliberately:

```text
course-automation.js            page inventory and DOM actions
course-automation-background.js authorization, chunking and reports
CourseAutomation.kt             decision/state machine
PageController.kt               bridge/session orchestration
CourseProgressSession.kt        saved progress and module sequencing
```

### `course-automation.js`: page inventory and actions

[`course-automation.js`](../../../shared/src/jvmMain/resources/chrome-extension/course-automation.js) runs on the Sagar site and inspects the visible dashboard/course page. It creates a random document id so actions are bound to the exact loaded document, not just a URL.

It inventories:

- course cards and their stable course ids;
- module and lesson headings;
- video elements, current position, duration, playback state and playback speed;
- expandable rows and visible buttons;
- assessment and quiz questions;
- options, selected state and enabled state;
- Next, Start, Submit, End Test, Retry and certificate controls;
- pass/fail result and score;
- the profile name and course/module context;
- the page's progress marker.

It also recognizes the quiz-learning screen. After a quiz answer is submitted, the page feedback is read to distinguish the selected answer from the displayed correct answer. Kotlin can then add a new question or correct an existing answer bank entry.

Actions are document-bound. Before clicking, the script checks the session, request, page identity, visibility and control state. It supports:

- DOM actions for normal course controls;
- actual video playback and playback speed changes without seeking;
- a browser-click fallback for controls that require a real Chrome click;
- a limited native-click fallback where the app receives a screen coordinate only after the page validates it.

### `course-automation-background.js`: authorization and transport

[`course-automation-background.js`](../../../shared/src/jvmMain/resources/chrome-extension/course-automation-background.js) is loaded into the service worker by `background.js`. It is the security gate for Sagar messages.

It only authorizes:

- before the run has found its course tab, the selected tab of the last-focused Chrome window; after that, only that
    course tab, in front or in the background (1.17.0);
- the Sagar dashboard origin;
- a current `courseAutomation.session` from the app;
- a fresh top-frame dashboard/course report;
- a frame whose document id matches the action;
- an action whose request and document match the command currently published by Kotlin.

It removes assessment/profile/progress data from child frames and limits cross-origin frames to video state. It rejects oversized snapshots and sends accepted snapshots back as `courseChunk` events.

It also keeps the course tab working (1.16.0): every second during a run it sends `courseWake` to the course tab, so the page script reads the page even when Chrome slows a hidden or covered tab's timers; a tab that doesn't answer gets a new copy of the script (`chrome.scripting`, at most every 10 seconds), as does every open course tab after an install, update or reload. On the app's `reloadPageRequest` it reloads the run's own course tab once, in front or in the background, and replies `smyPageReloaded`. See [when a run stops moving](30_HOW_AUTOPILOT_WORKS.md#when-a-sagar-mein-yog-run-stops-moving).

**In front only for answering (1.17.0, owner decision, 3 December 2026).** Everything else (the dashboard, module pages,
videos, moving between lessons, reloads, certificate downloads) runs with the course tab in the background, so you can
work in another window. `gateCourseAction` holds back these actions while the tab is behind: `assessmentStart`,
`assessmentAnswer`, `assessmentNext`, `assessmentSubmit`, `assessmentConfirmSubmit` and `assessmentRetry`, for chapter
quizzes and module assessments alike.

1. The extension shows a browser notification, "Bringing the course to the front in 5 seconds", and sends
    `smyFrontSoon` (reason `answer`); the app shows the same line as the run's status, on the desktop and the phone.
2. After 5 seconds it selects the tab and focuses its window (restoring it if minimised), checks that it is in front,
    and sends `smyFront` with `success`. Only then is the answer handed to the page.
3. If you switch away while it answers, it is brought back once more (5-second notice again). After that it sends
    `smyFrontWaiting` and waits, with "Bring the course tab to the front to continue answering", until you do.
4. Any other step (a video, the dashboard) ends the answering stretch and resets that count.

"In front" means the selected tab of a window that isn't minimised and that Chrome focused last; Chrome needn't be the
focused app (on Linux the AutoPilot window takes focus while it shows live status).

A video that won't start while hidden (play requested for 10 seconds without success) brings the tab forward once per
video, with the same notice, then you can switch away again. The course tab is marked `autoDiscardable: false` for the
run, so Memory Saver doesn't put it to sleep, and released when the run stops. Keep the course in its own window and
don't switch tabs inside it; a covered window is fine.

Snapshots are split into 1000-character chunks because the local bridge limits event bodies to 16 KiB. A snapshot has a generated id, an ordered index and a total count. The Kotlin assembler refuses missing, duplicated, mixed-session or out-of-order chunks.

### `CourseAutomation.kt`: the decision maker

[`CourseAutomation.kt`](../../../feature/home/src/commonMain/kotlin/com/amc/home/domain/CourseAutomation.kt) contains the course domain models and state machine. It decides:

- which course/module/lesson is next;
- whether videos must be watched before assessment;
- whether a quiz should be answered automatically;
- whether an answer comes from the bank or needs user review;
- whether automatic, review-approval or manual assessment mode applies;
- when to ask permission before starting or submitting an assessment;
- how to retry a failed assessment;
- when a passed module may be recorded;
- when certificate handling must pause for user confirmation;
- how lesson/module completion is handed to persistent progress.

The extension never makes these policy decisions. It only reports the page and carries out the current action.

### `PageController.kt`: orchestration

[`PageController.kt`](../../../feature/home/src/commonMain/kotlin/com/amc/home/domain/PageController.kt) owns the process-scoped Chrome routine. It:

- creates the course session with the selected routine settings;
- publishes commands to the bridge;
- consumes course chunks and action acknowledgements;
- feeds snapshots into `CourseProgressSession` and `CourseAutomationSession`;
- updates live status and the running screen;
- handles user approvals, manual answers, retries and module actions;
- records progress and run history;
- stops and clears all active sessions safely;
- reloads the course tab once when the run stops moving outside a wait or an assessment (`CourseStallRecovery`).

The command is suppressed while a progress/profile confirmation or manual-answer decision blocks the course. This is why the page can remain visible in Chrome while the app waits for the user's choice.

## DGS e-learning automation

The DGS channel is separate from the Sagar course channel:

```text
dgs-elearning.js            DGS page/e-book/video inventory and playback
dgs-elearning-background.js authorization, reading reports and actions
dgs-browser-clicks.js       restricted browser/native click path
DgsSession.kt               navigation and reading state
DgsStudy.kt                saved study records and timing
```

### `dgs-elearning.js`

[`dgs-elearning.js`](../../../shared/src/jvmMain/resources/chrome-extension/dgs-elearning.js) recognizes the DGS home page, e-book page and YouTube embed frames. It reports course lists, e-book page identity, outline position, reading readiness, media state and playback speed. It can select a course, move to the next/previous page and play a real video without seeking.

Assessments in this channel remain manual. The script deliberately does not inventory or submit DGS assessments.

### `dgs-elearning-background.js`

[`dgs-elearning-background.js`](../../../shared/src/jvmMain/resources/chrome-extension/dgs-elearning-background.js) verifies the DGS origin, bound tab, session, page, request and permitted action before returning a DGS command. The run binds the tab selected when it starts; after that the tab may be in the background (1.18.0). It reports `dgsReading`, `dgsBrowserAction` and validated click events to the app.

### `dgs-browser-clicks.js`

[`dgs-browser-clicks.js`](../../../shared/src/jvmMain/resources/chrome-extension/dgs-browser-clicks.js) is a narrow fallback for DGS controls that do not respond reliably to DOM events. It does not expose a general remote mouse. It checks the current command, page, action, course identity, viewport and coordinates before asking the app to perform the click.

## How a course action is authorized

Every course action follows this sequence:

```text
1. Kotlin publishes session + request + document + action.
2. The course page reports a matching inventory.
3. The service worker verifies tab, origin and session; an answering action also needs the tab in front.
4. The page verifies document, page identity and visible control.
5. The page performs the single requested action.
6. The service worker reports accepted/refused.
7. Kotlin acknowledges it and chooses the next action.
```

An action is not repeated merely because the same button is still visible. The request id and document-bound action key prevent duplicate clicks while a page is rendering or a response is delayed.

For a certificate, the page reports pass and the visible certificate control. Depending on the routine setting, Kotlin either asks the user to download/confirm or sends the controlled download action. The certificate store then verifies the expected file before module completion is recorded.

## How snapshots and actions are correlated

There are several identities, each with a different purpose:

| Identity | Purpose |
| --- | --- |
| Bridge version | Tells the extension that a new app command is available. |
| Course session | Separates one running routine from an old or restarted routine. |
| Document id | Separates a freshly loaded page from a previous page at the same URL. |
| Snapshot id/index/total | Reassembles one large inventory safely. |
| Action request | Ensures one requested click/play/answer is acknowledged once. |
| Element id | Identifies a visible DOM control inside the current document snapshot. |

The Kotlin [`CourseSnapshotAssembler`](../../../feature/home/src/commonMain/kotlin/com/amc/home/domain/CourseSnapshotAssembler.kt) drops incomplete or inconsistent snapshots. This prevents a partial inventory from triggering an assessment answer or a module transition.

## Safety and privacy boundaries

- The bridge listens only on `127.0.0.1:47613`.
- Requests are checked using browser-controlled origin/fetch headers.
- Course actions come only from the run's own course tab; answering also needs it in front.
- Session, document, page and request identities must all match.
- Child frames cannot report assessment controls or profile/progress data.
- Cross-origin frames are limited to video state where needed.
- Generic page reports use hashes and measurements instead of sending page text to Kotlin.
- Events have a size limit and snapshots have a chunk limit.
- The extension does not receive passwords or general form contents.
- The app decides whether to answer, submit, pause, retry or ask the user.
- A stop command clears the active session and prevents stale JavaScript commands from continuing.

## Troubleshooting

### The app says the extension is disconnected

1. Confirm AutoPilot is running.
2. Open `chrome://extensions`.
3. Find **AutoPilot Page Helper** and click **Reload**.
4. Return to the course tab (it may stay in the background except while answering).
5. Check Settings → Browser connection for the connected extension version.

If the extension folder is missing or stale, use the app's **Show extension folder** action. The desktop app rewrites changed files from its bundled copy at startup.

### The app waits for the course list

At the start of a run the course tab must be the selected tab in Chrome, so the run can find it; after that it may
go to the background. Refresh the dashboard after reloading the extension. The app never acts on another tab or a page
outside the allowed dashboard path.

### The app is waiting at a quiz or certificate page

Keep the Chrome tab active and inspect the visible page. The app may be waiting for a user approval, an unknown answer, a manual certificate download confirmation, or a page control that did not pass the document/page/request checks. The live status and Activity log show which state is blocking the next command.

### The extension version is old

The version comes from [`manifest.json`](../../../shared/src/jvmMain/resources/chrome-extension/manifest.json). Restart AutoPilot so it syncs the bundled files, then click **Reload** in `chrome://extensions`.

## Code map

| File | Responsibility |
| --- | --- |
| [`manifest.json`](../../../shared/src/jvmMain/resources/chrome-extension/manifest.json) | Manifest V3 name, version, permissions, host permission and script registration. |
| [`background.js`](../../../shared/src/jvmMain/resources/chrome-extension/background.js) | Service worker, local polling, active-tab/frame aggregation and shared channel. |
| [`content.js`](../../../shared/src/jvmMain/resources/chrome-extension/content.js) | Generic scroll, video watching, page signatures and requested text clicks. |
| [`course-automation.js`](../../../shared/src/jvmMain/resources/chrome-extension/course-automation.js) | Sagar page inventory, video/quiz/assessment/certificate DOM actions. |
| [`course-automation-background.js`](../../../shared/src/jvmMain/resources/chrome-extension/course-automation-background.js) | Sagar authorization, session checks, chunk transport and action reports. |
| [`dgs-elearning.js`](../../../shared/src/jvmMain/resources/chrome-extension/dgs-elearning.js) | DGS course/e-book/video inventory and playback. |
| [`dgs-elearning-background.js`](../../../shared/src/jvmMain/resources/chrome-extension/dgs-elearning-background.js) | DGS command authorization and reports. |
| [`dgs-browser-clicks.js`](../../../shared/src/jvmMain/resources/chrome-extension/dgs-browser-clicks.js) | Restricted DGS browser/native click fallback. |
| [`LocalBridge.kt`](../../../autopilot/localbridge/src/commonMain/kotlin/com/amc/autopilot/localbridge/LocalBridge.kt) | Platform-neutral bridge contract. |
| [`LocalBridge.jvm.kt`](../../../autopilot/localbridge/src/jvmMain/kotlin/com/amc/autopilot/localbridge/LocalBridge.jvm.kt) | Loopback HTTP server and long-polling implementation. |
| [`BrowserExtension.jvm.kt`](../../../shared/src/jvmMain/kotlin/com/amc/autopilot/platform/BrowserExtension.jvm.kt) | Bundled extension version, copying and update logic. |
| [`PageController.kt`](../../../feature/home/src/commonMain/kotlin/com/amc/home/domain/PageController.kt) | Publishes commands, consumes events and owns the Chrome routine lifecycle. |
| [`CourseAutomation.kt`](../../../feature/home/src/commonMain/kotlin/com/amc/home/domain/CourseAutomation.kt) | Sagar decision/state machine and course policies. |
| [`CourseSnapshotAssembler.kt`](../../../feature/home/src/commonMain/kotlin/com/amc/home/domain/CourseSnapshotAssembler.kt) | Ordered, bounded snapshot chunk reassembly. |
| [`CourseProgressSession.kt`](../../../feature/home/src/commonMain/kotlin/com/amc/home/domain/CourseProgressSession.kt) | Saved module/video/assessment/certificate progress and sequencing. |
| [`DgsStudy.kt`](../../../feature/home/src/commonMain/kotlin/com/amc/home/domain/DgsStudy.kt) | DGS study timing and saved reading state. |

## Tests that protect this connection

The most relevant tests are:

- [`BrowserExtensionTest.kt`](../../../shared/src/jvmTest/kotlin/com/amc/autopilot/platform/BrowserExtensionTest.kt) — bundled files, manifest host permission and sync behavior.
- [`JvmLocalBridgeTest.kt`](../../../autopilot/localbridge/src/jvmTest/kotlin/com/amc/autopilot/localbridge/JvmLocalBridgeTest.kt) — loopback endpoints, long polling, request rejection and event size limits.
- [`CourseAutomationTest.kt`](../../../feature/home/src/commonTest/kotlin/com/amc/home/domain/CourseAutomationTest.kt) — course decisions, answer handling and assessment states.
- [`PageControllerTest.kt`](../../../feature/home/src/commonTest/kotlin/com/amc/home/domain/PageControllerTest.kt) — command/event protocol, approvals, progress and stale-action protection.
- [`CourseAutomationTest.kt` integration resources](../../../shared/src/jvmTest/resources/course-automation-background.test.cjs) — service-worker authorization and action correlation.
- [`LiveChromeExtensionTest.kt`](../../../shared/src/jvmTest/kotlin/com/amc/autopilot/integration/LiveChromeExtensionTest.kt) — browser-level extension smoke tests.
- [`LiveCourseAutomationTest.kt`](../../../shared/src/jvmTest/kotlin/com/amc/autopilot/integration/LiveCourseAutomationTest.kt) — live-style course inventory and action flow.

Run focused checks from the project root with:

```sh
./gradlew :autopilot:localbridge:jvmTest :shared:jvmTest :feature:home:jvmTest
```

Live site tests should only be run when explicitly requested and require the user's signed-in Chrome session.
