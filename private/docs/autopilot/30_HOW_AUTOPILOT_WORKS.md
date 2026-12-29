# 30 — How AutoPilot works

**Type:** explanation · **Layer:** autopilot · **Checked:** 2026-12-29

## Overview

This document explains how AutoPilot works, from launch to the last click. It describes what each part of the app does,
how the parts talk to each other and how the app talks to Chrome. Read it to understand the design before you change the
app.

## Technical

[All guides](../00_INDEX.md)

This document follows the app from launch to the last click: what each part does, how the parts talk to each other, and how the app talks to Chrome. For setup and build commands, see the [README](../../../README.md) and [one-command builds](20_ONE_COMMAND_BUILDS.md).

Updated 1 December 2026 for the required AMC sign-in (the app's first screen, on desktop and Android); 28 November 2026 for AMC Q&A sync (AMC is the source of truth for every approved entry), accounts and machines (the service was renamed from Compass); 13 November 2026 for the `shared` / `androidApp` / `desktopApp` layout, the course routines (Sagar Mein Yog automation, DGS E-Learning) and the `~/.autopilot` data folder. The web page helper and course helper routines were retired on 9 November 2026.

## Contents

1. [The big picture](#1-the-big-picture)
2. [Project layout](#2-project-layout)
3. [What happens at launch](#3-what-happens-at-launch)
4. [Talking to the operating system](#4-talking-to-the-operating-system)
5. [Hot keys](#5-hot-keys)
6. [Routines: the clicker](#6-routines-the-clicker)
7. [How the app talks to Chrome](#7-how-the-app-talks-to-chrome)
8. [The Chrome extension](#8-the-chrome-extension)
9. [Course routines: Sagar Mein Yog and DGS](#9-course-routines-sagar-mein-yog-and-dgs)
10. [Scroll and click, step by step](#10-scroll-and-click-step-by-step)
11. [Videos, step by step](#11-videos-step-by-step)
12. [Every way a run can stop](#12-every-way-a-run-can-stop)
13. [What gets saved, and where](#13-what-gets-saved-and-where)
14. [Screens, ViewModels and navigation](#14-screens-viewmodels-and-navigation)
15. [Privacy and security](#15-privacy-and-security)
16. [Build, install and release](#16-build-install-and-release)
17. [Testing](#17-testing)
18. [Limits and troubleshooting](#18-limits-and-troubleshooting)
19. [Timings and limits reference](#19-timings-and-limits-reference)

---

## 1. The big picture

AutoPilot does two different kinds of work:

| | Clicker (routines) | Chrome routines |
| --- | --- | --- |
| **Works in** | Any app | Chrome only |
| **Knows about** | Screen positions only | The page: buttons, scrolling, videos, course pages and assessment questions |
| **Clicks by** | The operating system, at a screen position | The extension inside the page (Sagar Mein Yog), Chrome-native input through the `debugger` permission (DGS navigation), or the operating system at a screen position (Scroll and click) |
| **Needs the extension** | No | Yes |

This split exists because of one limit: **the desktop app can't see inside a web page.** It knows where the pointer is and which app is in front, but not whether a page has reached the bottom or has a video on it. Only code running inside Chrome can see that, which is why there's an extension. In turn, the extension can't see hot keys pressed in other apps or click outside the page, so the two work as a pair.

```mermaid
flowchart LR
    User([You]) -->|F6, F7, F9, buttons| App
    subgraph App[AutoPilot desktop app]
        UI[Screens and ViewModels]
        CC[ClickController]
        PH[PageController]
        Auto[core:automation]
        Bridge[core:localbridge]
        UI --> CC
        UI --> PH
        CC --> Auto
        PH --> Auto
        PH --> Bridge
    end
    Auto -->|mouse clicks, key state, front app| OS[macOS or Windows]
    OS -->|real clicks| Chrome
    OS -->|real clicks| Other[Any other app]
    subgraph Chrome[Google Chrome]
        BG[background.js<br/>one per browser]
        CS[content.js<br/>one per frame]
        BG <--> CS
    end
    Bridge <-->|HTTP on 127.0.0.1:47613| BG
```

---

## 2. Project layout

The project uses Kotlin Multiplatform and Compose Multiplatform. Modules depend in one direction: the app modules (`shared`, with the `androidApp` and `desktopApp` shells and the iOS app on top) use features, and features use core modules. A feature never uses another concrete feature; `verifyFeatureModuleBoundaries` enforces that part in the build.

| Module | Job |
| --- | --- |
| `shared` | The shared app: `App.kt`, `AppServices.kt`, navigation, the desktop window (`DesktopApp.kt`), saved-file setup, and the bundled extension |
| `androidApp` | The Android app shell: `MainActivity`, `MainApplication`, manifest and launcher icons |
| `desktopApp` | The desktop app shell: `main()` and the MSI, DMG and DEB packaging |
| `core:automation` | The only code that touches the mouse, keyboard state, Accessibility permission and front app |
| `core:localbridge` | The HTTP link to a trusted local client. It carries JSON and doesn't interpret it |
| `core:persistence` | `PreferencesStore` (DataStore) for settings, routines and history; `AppRoomDatabase` (`autopilot.db`) for saved course progress |
| `core:ui` | Theme, palettes, scaffold, app bars, toasts, navigation helpers |
| `core:common`, `core:logger` | Platform and time helpers, logging |
| `core:network`, `core:notifications`, `core:transfer` | Inherited from the template and not used by this app |
| `feature:home` | The Routines tab and the Running routine screen: every kind of routine, the editor, `ClickController` and `ClickRun` for click routines, `PageController` with `ScrollClickRun`, `CourseAutomationSession` and `DgsSession` for Chrome routines, answer banks and course progress |
| `feature:activity` | The Activity tab and its history store |
| `feature:settings` | The Settings tab, and on desktop the AMC sync and Help sections |
| `feature:shared` | `AppPreferences`, `RunRecord`, `RunOutcome`, `RunHistoryStore`, the Q&A bank names and database contract (`AnswerBankFiles`) and the browser-extension status, used by several features |
| `iosApp` | iOS entry point. The app opens there and says it's desktop-only |

The template's core modules are kept identical to the Zynk template. That's why the root build pins a `zynk.*` resource package for `core:ui`, and why the template's spare `RouteTopLevel.Sync` route is left unused.

### Routine types

The Routines page lists every routine, whatever its kind, and **New routine** asks which kind to create. Each kind is a `Routine` subtype in `ClickRoutine.kt`, saved with a `type` field:

| Kind | Saved as | Runs in | What it does |
| --- | --- | --- | --- |
| Click routine | `ClickRoutine` (`click`) with the pointer as its target | `ClickController` with `ClickRun` | Clicks wherever the pointer is, in any app ([section 6](#6-routines-the-clicker)) |
| Multi-point click | `ClickRoutine` (`click`) with a list of points | `ClickController` with `ClickRun` | Clicks a list of steps in order, each with its own wait and button, once or repeated |
| Scroll and click | `ScrollClickRoutine` (`scrollClick`) | `PageController` with `ScrollClickRun` | Scrolls a Chrome page to the bottom, plays videos, clicks a spot, repeats ([section 10](#10-scroll-and-click-step-by-step)) |
| Sagar Mein Yog automation | `CourseAutomationRoutine` (`courseAutomation`) | `PageController` with `CourseAutomationSession` | Works through unfinished courses and videos on sagarmeinyog.com and handles module assessments in the chosen mode ([section 9](#9-course-routines-sagar-mein-yog-and-dgs)) |
| DGS E-Learning | `DgsELearningRoutine` (`dgsELearning`) | `PageController` with `DgsSession` | Reads DGS e-book pages and watches their videos until the study-time target ([section 9](#9-course-routines-sagar-mein-yog-and-dgs)) |

To add a kind: add a `Routine` subtype and a `RoutineKind` entry, teach `RoutineDraft` to edit it, add its editor section, and give it a runner that `ClickController.start` hands it to. Routines saved before kinds existed have no `type` and load as click routines. The retired kinds (`pageHelper`, `courseHelper`, and `marineSamraj`, retired on 22 December 2026 by the owner's decision: the MarineSamraj public Q&A routine, its Chrome extension scripts and its bank are gone) are skipped when routines load or are imported, without disturbing the others (`PreferencesRoutineRepositoryTest`). A skipped routine is dropped from the saved list the next time any routine is saved; its Q&A file (`marinesamraj.db`), progress records and run logs stay on disk, untouched and unused. Older AutoPilot builds that still sync the `marinesamraj` bank are answered harmlessly by AMC ([the contract's retired banks](../shared/01_QA_SYNC_API.md#retired-banks)).

---

## 3. What happens at launch

1. **`desktopApp`'s `main.kt`** calls `runDesktopApp()` in `shared` (`desktop/DesktopApp.kt`). That starts logging, writes the bundled Chrome extension to `~/.autopilot/extensions/chrome` in the background (only changed files), and opens the desktop window, restoring its size and position. `DesktopTitleBar` fits the window to the desktop shell: on a Mac the title bar is see-through with the content running under it, so the app's toolbar shares the row with the system's window buttons (as in Android Studio), and `apple.awt.application.appearance=system` keeps those buttons in the Mac's light or dark style. On Windows, one custom toolbar row contains the app identity and caption controls. `WindowsNativeCaption` retains the native resizable-frame and caption capabilities Windows uses for Snap Layouts, while removing the extra native title row. It exposes the maximize control to native Windows hit testing and empty caption space for dragging and double-click maximize/restore. Resize edges retain their native behavior. Other controls retain their regular app input. The app icon navigates Home. `DesktopCaptionClicks` handles unconsumed double-clicks without taking drag or button gestures.
2. **`App.kt`** runs and calls `AppServices.get()`, which creates the process-wide services once.
3. **`AppServices`** creates, in order:
   - the preference stores, for settings (`DesktopDataPaths` first moves any older files into the `~/.autopilot` subfolders, never overwriting)
   - `DesktopAutomation`, which starts the hot-key polling loop
   - the routine repository, the history store, the routine Q&A databases (`~/.autopilot/databases/qa/`; none ships with the app, see [Q&A databases: the first download](#qa-databases-the-first-download)) and the course-progress repository (`autopilot.db`)
   - `LocalBridge`, which starts the HTTP server on `127.0.0.1:47613`
   - `PageController`, which runs Chrome routines and publishes its first state to the extension
   - `ClickController`
4. **The theme waits for settings.** `App` draws nothing until the saved theme is read, so the app never flashes the wrong colours.
5. **The scaffold and navigation appear**, with three tabs: Routines, Activity and Settings. The Chrome extension's setup is in Settings.

The controllers live in `AppServices`, not in a screen, because hot keys and running routines have to keep working whichever tab is open.

**On close:** `AppServices.shutdown()` stops any routine, cancels all background work (which also ends a Scroll and click run), closes the server and stops hot-key polling. Because the process is exiting, recording the interrupted run is best effort.

**If the port is taken:** another program, usually a second copy of AutoPilot, may hold port 47613. Click routines still work, but a selected Chrome routine shows "Can't reach Chrome" on the Routines page and won't start.

---

## 4. Talking to the operating system

Everything goes through the small interfaces in `DesktopAutomation.kt`, so the rest of the app doesn't know which operating system it's on:

| Interface | What it does | macOS | Windows |
| --- | --- | --- | --- |
| `PointerDevice` | Read the position, click, detect corners and the app's own window | Java AWT `Robot` | Java AWT `Robot` |
| `InputAccessGate` | Check and ask for permission | `AXIsProcessTrusted` (Accessibility) | Always granted |
| `HotKeyMonitor` | Report key presses | `CGEventSourceKeyState`, polled | `GetAsyncKeyState`, polled |
| `ForegroundApps` | Name the front app, list apps, bring an app forward | `lsappinfo`, `open -a` | Win32 calls, `SetForegroundWindow` |
| `DesktopAutomation.setDisplayAwake` | Stop the display sleeping | `caffeinate -d` | `SetThreadExecutionState` |

Linux, Android and iOS use `UnsupportedDesktopAutomation`, where every action reports that it did nothing.

**How a click is sent (`AwtPointerDevice`):**

1. Move the pointer to the point, then wait 5 ms. With no point, it re-sends the current position, because on macOS `Robot` otherwise presses at the last place it moved to.
2. Press, hold for 5 ms, release. The short hold matters because some pages ignore a press and release in the same instant.
3. For a double click, wait 30 ms and repeat.

**Keeping the display on:** with the Settings switch on, `AppServices` watches the running state and holds the display awake only while a routine (including its countdown), auto-scroll or a Scroll and click run is going. It lets go when that ends, and the display then sleeps as usual. On a Mac, `caffeinate -w` is tied to the app's process, so a crash can't leave the display awake. It doesn't stop you locking the screen or closing a laptop lid, and clicks can't reach a locked screen.

**macOS permission:** without Accessibility, `Robot` fails silently, so the app checks before starting and asks if needed. The installed app isn't properly code-signed, so macOS may treat each new build as a different app, and the permission often has to be granted again after a reinstall. A run from the IDE or Terminal uses that program's permission instead.

---

## 5. Hot keys

| Default key | Job | Handled by |
| --- | --- | --- |
| F6 | Start or stop the selected routine; stop a Scroll and click run | `ClickController` |
| F7 | Record the pointer position while picking | Both controllers, when they're picking |
| F9 | Stop a Scroll and click run | `PageController` |

**How keys are detected:** `PollingHotKeyMonitor` asks the operating system every 30 ms whether each of F1 to F12 is down. `HotKeyEdgeDetector` turns that into single presses, so holding a key counts once, and a key already held when polling starts doesn't count.

This is deliberately not a keyboard hook. It only ever looks at function keys, so it can't see what you type. It also means **the key isn't swallowed**, so the app in front receives it too.

**Only one routine runs at a time.** Every kind of routine starts and stops through `ClickController`, which runs click routines itself and hands Chrome routines to `PageController`. `start()` does nothing while any routine runs, so two can never move the pointer at once.

**F6 never does two things at once:** if any routine runs, F6 only stops it. Press it again to start the selected routine.

Settings refuses to give one key two jobs, and explains the clash.

---

## 6. Routines: the clicker

### What a routine holds

`ClickRoutine` stores a name, a target (the pointer, or a list of points), a button, single or double click, an interval, a random extra wait, a stop limit, an optional "only in this app", and a start delay.

**A routine with points is a multi-point click.** `ClickRoutine.kind` comes from its target, so both kinds share one saved type and one runner, and routines saved before the split need no change. The editor shows each kind its own sections: a multi-point click lists its steps as one-line rows that open for editing, with **Pick again** to re-pick one step's spot, and a **Repeat** section (Once, a number of times, until stopped, for a set time).

**Points run as a sequence.** Each `ClickPoint` can carry its own `delayMillis` (the wait before its click, counted from the click before it) and its own `button`. The very first click comes straight after the start delay; on a repeat, the first point's wait follows the last point's click. A point saved before these existed uses the routine's interval and button, and the editor shows those values so they can be changed. The editor's arrows reorder the points. `RunLimit.Passes(n)` stops after the list has run `n` times, so 1 runs it once.

The editor keeps numbers as text in `RoutineDraft`, so half-typed values aren't lost. `validate()` checks them, and `toRoutine()` builds the routine once they pass.

### Picking points

`RoutineEditorViewModel.startCapture()` listens to `ClickController.captures`. Each F7 press adds the current pointer position as a point, so you can pick several without returning to the app.

### Running one

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> CountingDown: Start or F6
    CountingDown --> Idle: Stopped (nothing recorded)
    CountingDown --> Running: Delay over
    Running --> Idle: Finished or stopped (recorded)
```

`ClickController` owns the state. `start()` checks permission, then sets `CountingDown` *before* launching the work, so a second key press can't start a second run. It counts down one second at a time, then hands over to `ClickRun`.

### The click loop (`ClickRun.execute`)

Each pass does the following:

1. Finish if the limit is reached.
2. Run the **safety checks** ([section 12](#12-every-way-a-run-can-stop)).
3. Work out the next point, and check whether it should wait:
   - **Wrong app in front** (`WaitingForApp`), when "only in this app" is set.
   - **On its own window** (`OverOwnWindow`), when the click would land on AutoPilot's focused window. This keeps Stop reachable.
   - While waiting it forgets where it last put the pointer, because you may move the mouse to switch apps.
4. Click, count it, and move to the next point, wrapping back to the first.
5. Wait for the interval plus any random extra. It waits in slices of up to 50 ms and re-checks safety each time, so a long interval never delays a stop.

When the run ends, `ClickController` writes a `RunRecord` to history, even if it was cancelled.

---

## 7. How the app talks to Chrome

### The transport

The app runs a tiny HTTP server (`JvmLocalBridge`, built on the JDK's `HttpServer`) on `127.0.0.1:47613`. Loopback means it can only be reached from this computer. The extension is always the one that connects, because a browser extension can't accept incoming connections.

There are two endpoints:

| Endpoint | Direction | Purpose |
| --- | --- | --- |
| `GET /state?after=N` | App → extension | Long poll: "give me the latest commands" |
| `POST /event` | Extension → app | "Here's something that happened", as JSON, up to 16 KB |

### Long polling

`GET /state` tells the app the last version the extension has seen:

- If the app has something newer, it answers straight away.
- If not, it **holds the request open for up to 20 seconds**, and answers the moment `publish()` is called.
- The extension then immediately asks again.

So a command reaches Chrome almost instantly without constant requests. The app compares with "not equal" rather than "greater than", so an extension still holding a version from before an app restart catches up.

The extension gives up on a poll after 30 seconds and on an event after 10 seconds, then asks again, so a request that never gets an answer (for example after the computer slept) can't stop the link for good. In the app, `PageController` moves each incoming message straight into its own queue (up to 20,000 messages) and handles it from there, so a slow step such as a database write never holds up the bridge, whose own buffer is small and drops what doesn't fit. One message that fails is logged (`bridge.messageFailed`) and the next is handled as usual.

```mermaid
sequenceDiagram
    participant E as background.js
    participant B as LocalBridge
    participant C as PageController
    E->>B: GET /state?after=-1
    B-->>E: {"version":1,"state":{...}}
    E->>B: GET /state?after=1
    Note over B: Held open, nothing new
    C->>B: publish(new command)
    B-->>E: {"version":2,"state":{...}}
    E->>B: GET /state?after=2
    E->>B: POST /event {"type":"found","label":"Next"}
    B->>C: incoming message
```

### Who counts as connected

The bridge reports `connected` while a poll is waiting, or if it heard from the extension in the last 5 seconds. So when Chrome closes, the app notices within about 5 seconds.

### What the app sends: `HelperCommand`

```json
{
  "enabled": true,
  "scrolling": true,
  "pixelsPerSecond": 60,
  "words": ["Next", "Continue", "Play", "Watch video"],
  "advance": 3,
  "autoRun": true,
  "watchVideos": true
}
```

| Field | Meaning |
| --- | --- |
| `enabled` | A Chrome routine is running. When off, the extension does nothing |
| `scrolling` | Scroll the page now |
| `pixelsPerSecond` | Scroll speed |
| `autoRun` | A Scroll and click run is going, so report where the page is |
| `watchVideos` | Stop for videos during that run |
| `clickText`, `clickRequest` | A Scroll and click step that clicks by visible text, and its request number |
| `courseAutomation` | A Sagar Mein Yog run: its session, the next action (open, play, answer, submit…) and the playback speed |
| `dgs` | A DGS E-Learning run: what to read, play or open next |
| `words`, `advance`, `course` | Kept for compatibility with older extensions; always empty, `0` and `false` since the page helper and course helper were retired |

Actions are numbered requests. The extension acts only on a number it hasn't handled, and reports `accepted` or `refused`, so a reconnect can never replay an old action.

### What the extension sends: events

| Event | Example | Meaning |
| --- | --- | --- |
| `extensionVersion` | `{"type":"extensionVersion","version":"1.14.1"}` | The running extension's version; Settings compares it with the bundled one |
| `page` | `{"type":"page","focused":true,"atBottom":true,"signature":"…","video":"none"}` | During a Scroll and click run: where the page is |
| `needsPlay`, `playing` | `{"type":"needsPlay"}` | A video needs a press of play, or is playing |
| `textClicked` | `{"type":"textClicked","request":3,"success":true}` | Result of a click by text |
| `courseChunk`, `courseAction` | — | Sagar Mein Yog page inventory (course, lesson and assessment state, split into chunks) and action results |
| `dgsReading`, `dgsClick`, `dgsBrowserAction` | — | DGS page and video state, and navigation results |
| `found`, `videoEnded` | — | Older extension events, still accepted |

The app ignores anything malformed or unknown.

### How the link is secured

There's no password. Instead it relies on headers that the browser sets and page scripts can't change (`JvmLocalBridge.isAllowed`):

- A request with an `Origin` header is accepted only if it's exactly `chrome-extension://ebilomdffnbhihdfgkeienfcbceomkap`.
- Chrome sends no `Origin` on the extension's own GET, so a request without one must carry `Sec-Fetch-Site: none` and `Sec-Fetch-Mode: cors`.
- Anything else gets a 403.

That extension ID is fixed by the public `key` in `manifest.json`, and `BrowserExtensionTest` checks that the two match.

This stops **web pages** from driving the app. It doesn't stop **another program already on your computer**, which could send the same headers. Such a program could read the helper's settings or send false events, such as a fake "at the bottom", but that program would already be running on your machine. The port itself is set in `manifest.json`, `background.js` and `BrowserExtension.kt`, and a test checks they agree.

---

## 8. The Chrome extension

The files are in `shared/src/jvmMain/resources/chrome-extension/` and ship inside the app (version **1.19.0**, "AutoPilot Page Helper"). At every start the app writes them to `~/.autopilot/extensions/chrome/`, rewriting only changed files, and Chrome loads them from there as an unpacked extension. The Firefox copy (its own manifest) goes to `~/.autopilot/extensions/firefox/`, beside it; until 4 December 2026 it sat inside the Chrome folder, and that old copy is removed. **Show extension folder** opens `extensions/`. After an update, press reload on the extension in `chrome://extensions`; Settings shows the bundled and running versions.

**Permissions:** `alarms`; `debugger`, used only for DGS navigation when a plain in-page click moved nothing (it attaches to the bound DGS tab for one pending request, then detaches, and is never used to read pages or network traffic; Chrome shows "started debugging this browser" while it is attached), never for Sagar Mein Yog (owner decision, 2 December 2026); `scripting`, used only to put `course-automation.js` back into an open sagarmeinyog.com tab whose copy was cut off (see [reloading the extension](#reloading-the-extension)); and `host_permissions` for `127.0.0.1:47613` and `sagarmeinyog.com` only. `content.js` runs on all pages, because Scroll and click works on whichever page you use; the course scripts run only on their sites (sagarmeinyog.com, DGS and its YouTube embeds). A test confirms the only address in the scripts is the local one.

### Two scripts, two roles

| | `background.js` | `content.js` |
| --- | --- | --- |
| **Runs** | Once, as a Chrome service worker | Separately in every frame of every page, iframes included |
| **Can see the page** | No | Yes |
| **Can reach the app** | Yes | No, not directly |
| **Job** | The link to the app, and choosing which frame acts | Find buttons and videos, scroll, click |

They exchange Chrome messages. Each `content.js` sends a `tick`, and `background.js` answers with what that frame should do.

### The tick

Every frame sends a tick every **700 ms** when the helper is on, and every **2 seconds** when it's off:

```mermaid
sequenceDiagram
    participant F as content.js (one frame)
    participant B as background.js
    participant A as App
    F->>F: Find best button, video state, scroll position
    F->>B: tick {rank, label, area, reading, video}
    B->>B: Remember this frame. Is its tab active?
    B->>A: POST /event, only if something changed
    B-->>F: {enabled, words, scrolling, selected, autoRun, watchVideos, ...}
    F->>F: Highlight if selected, start or stop scrolling
```

Tabs that aren't active are told `enabled: false`, so background tabs do nothing.

### Choosing between frames

A page can have many frames, so `background.js` keeps a record of each (entries older than 3 seconds are ignored) and picks:

- **The button:** the frame reporting the best match for your words.
- **The scroller:** the frame with the largest scrollable area. Only this frame scrolls and reports the page's position.
- **Videos:** any frame's video holds up the whole page, because videos often sit in their own iframe.

### Finding a button (`findButton`)

1. Look through the page, including shadow DOM, for clickable things: buttons, links, `[onclick]`, `[role="button"]`, and so on.
2. Skip anything disabled, invisible, or with a label over 40 characters.
3. Rank by your word order. An exact label beats a word inside a longer label.

### Scrolling

`scrollStep` runs once per screen frame and adds up `pixelsPerSecond × time passed`, carrying the fraction over so slow speeds stay smooth. `findScroller` picks the largest scrollable element in the frame, which may be the page or a panel inside it.

### Staying alive

Chrome stops idle service workers after about 30 seconds. To avoid that, the worker makes a harmless API call every 20 seconds, and a one-minute alarm restarts it if Chrome stops it anyway. During a Sagar Mein Yog run the worker also messages the course tab every second (below), which keeps it busy too.

A stopped worker doesn't cut off the page scripts: their next message starts it again, and it reconnects to the app. It does forget which course tab and document it had bound, so an action reply from before the restart can be refused; the app then treats that action as unconfirmed, and the [stall recovery](#when-a-sagar-mein-yog-run-stops-moving) takes over if the run stops moving.

### Reloading the extension

Reloading or updating the extension cuts off the scripts already running in open tabs ("Extension context invalidated"), and Chrome doesn't inject the new ones until the tab is refreshed.

- **Sagar Mein Yog tabs refresh themselves, in effect.** After an install, update or reload the worker injects `course-automation.js` into every open sagarmeinyog.com tab, and during a run it injects it again into a course tab that stops answering (at most every 10 seconds). The new copy replaces a cut-off one, or an older version's, and leaves a working one alone. Each injection is logged (`extension.scriptInjected`).
- **Other pages still need a refresh.** For Scroll and click, `content.js` runs on every site, and the extension has no permission to inject into them. Until you refresh, a run shows "Reading the page", because nothing is reporting.

---

## 9. Course routines: Sagar Mein Yog and DGS

Both course routines run in `PageController` like Scroll and click, but the extension reads the course page itself and the app decides each step. The details for users are in the [README](../../../README.md); this section covers how they work.

### Sagar Mein Yog automation

`CourseAutomationSession` drives a run on sagarmeinyog.com:

1. The extension sends the page as `courseChunk` events: dashboard course cards, the course's chapters and video rows with their completion state, the current lesson's video, and on an assessment page the question, its options and the counter.
2. The session chooses the next action and publishes it in `courseAutomation`: open the next unfinished course or video, play at 1× (the site plays its videos at normal speed only, so there is no speed setting; owner decision, 3 December 2026), wait for the video's real `ended`, return to the course, and continue. Completed videos are skipped.
3. Assessments follow the routine's mode (see [Assessment modes and learning order](#assessment-modes-and-learning-order)). Answers come only from the selected answer bank, matched on the exact question and its full option set, after display-order labels are removed. There's no fuzzy matching and no AI. A missing or ambiguous answer pauses the run and plays the question alert.
4. Progress is saved to `autopilot.db` as it happens: completed lessons, all-video module markers and real assessment results, per user profile. The next run skips finished work ([saved progress](24_SAVED_COURSE_PROGRESS.md)).
5. The **Running routine** screen shows the current module, question, approvals and progress. Stop stays at the bottom.
   Its **Quizzes and assessments** section (owner request, 4 December 2026) lists the run's last 15 quiz and
   assessment steps, newest first, with the time: each question and the answer chosen, the site's verdict (correct,
   or wrong with the right answer), what was learned or corrected in the answer bank, and each assessment result.
   Problems show in the error colour.
6. **Notifications when the run needs you** (owner request, 4 December 2026). `attentionMoment` picks the most urgent
   "needs you" moment, most urgent first: a failed assessment, an answer to confirm, an unknown answer (asked on the phone,
   or no phone answering), an approval or certificate, or a profile to choose. `PageController` shows each new moment
   once through `AttentionNotifier`. The desktop (`DesktopAttention`) uses Notification Centre (`osascript`) on macOS,
   a tray toast on Windows and `notify-send` on Linux; a stall after five minutes is notified once by `AppServices`.
   Approvals and answers to confirm ring the question sound every 30 seconds like an unknown answer. A question sent
   to the phones while no phone answers turns the status red ("No phone is answering").
7. **Runs on the phones, and refresh from a phone** (owner request, 4 December 2026;
   [live API, Runs and refresh](../shared/09_LIVE_ASSESSMENT_API.md)).
    - `PageController.reportRun` sends the run's status through `AmcLiveRuns`. That covers the phase (`learning`,
      `assessment`, `needsYou`, `stalled`, `failed`, `finished`), the profile, module, status line, when the page last
      moved, and whether a refresh is allowed now. It's sent on change and every 30 seconds, and the run is deleted
      at the end.
    - `AmcLiveRuns` keeps its own live stream open while a run is, to hear `command` events.
    - **A refresh** (`refreshFromPhone`) is checked again on the computer. It's refused during an assessment
      (`CourseAutomationSession.refreshRefusal`), within a minute of the last one, or while the browser is
      disconnected.
    - Otherwise `CourseStallRecovery.requestRefresh` asks the extension to reload the course tab, the same way
      automatic recovery does, without counting as one of its reloads. The extension's `smyPageReloaded` reply answers the
      command; no reply within 25 seconds is reported as refused.
    - **Phones:** `LiveMonitor` keeps `runs` and the latest `commands`. Each SMY user card shows its run with
      **Refresh page**. The Live screen and each routine's screen under Progress group the runs by computer
      (`byComputer`); a computer with runs in more than one browser gets one tab per browser, named after it. `LiveAlerts`
      notifies once per run and phase for `needsYou`, `stalled` and `failed`, while the app is open.
    - **Starts set for later** (owner request, 5 December 2026;
      [live API, Starts set for later](../shared/09_LIVE_ASSESSMENT_API.md#starts-set-for-later)). `DelayedStarts`
      reports each waiting start as its own run: a new UUID (`DelayedStart.clientId`), `phase: "waiting"`, `startsAt`,
      the browser's name, no profile. `AmcLiveRuns` repeats it every minute like any run. Cancelling it, or a start
      that is skipped or refused, sends `DELETE`.
        - **The same run moves on.** `BrowserRuns.start(…, runClientId)` sets `PageController.handOverRunClientId`
          for that one start, and an SMY run reports under it instead of a new UUID, so the phones see the waiting
          card become the running one. DGS and OLP runs don't report to AMC while they run, so their
          waiting run is deleted when they start.
        - **On the phone** a waiting run shows "Waiting to start", a countdown to `startsAt` ticking every second
          (`countdownText` in `core:ui`, shared with the desktop) and the start time. It never notifies. An AMC
          without `startsAt` still parses.
8. **Several browsers at once** (owner decisions, 4 December 2026; design in
   [45_PLAN_MULTI_BROWSER_ROUTINES.md](45_PLAN_MULTI_BROWSER_ROUTINES.md)).
    - **Starting.** `BrowserRuns` starts browser routines (SMY, DGS, OLP) one per browser, at most
      five. The first run uses the app's own `PageController`, bound to its browser through `ScopedBridge`. Each
      further run gets its own controller, bridge, coroutine scope, live assessment (`runKey`) and run log, and they
      all end with the run.
    - **A run started without choosing a browser** binds to the first browser whose page answers it
      (`ScopedBridge.bindToFirstPage`), so a second profile's page never drives it.
    - **Delayed starts** (owner request, 4 December 2026). The browser dialog has a tick box per browser and a typed
      delay (`DelayedStarts.parseDelay`: empty or 0 is now, `45`, `1:30`, `2h`, at most a day), remembered per browser
      in `AppPreferences.browserStartDelays`.
        - `DelayedStarts` (in `ClickController`) starts each one once at its time. A browser not connected and free
          then is checked every 10 seconds for up to 10 minutes, then skipped with a message.
        - A delayed run sets `PageController.confirmSignedInProfile`: the signed-in Sagar Mein Yog person is confirmed
          without asking when exactly one saved profile matches (`approval.profileAutoConfirmed`).
        - Home and the running screen list them under **Starting later**, with Cancel.
        - When Start is pressed for a later Sagar Mein Yog start, `BrowserRuns.signedInSmyName` reads who is signed in
          there at once (owner request, 5 December 2026): it takes the browser briefly, asks Page Helper to find the
          course page (no routine, no action), takes `profileName` from the first top-frame snapshot within 30 seconds
          and lets the browser go. The name shows in Starting later and goes to the phones with the waiting run. It is
          skipped while any browser holds the assessment turn, since finding the page brings its tab forward.
    - **Browser names.** Chrome doesn't give an extension its profile's name, so the desktop app finds it:
      `browserProfileName` looks for the browser id in each Chrome and Edge profile's Page Helper storage
      (`<profile>/Local Extension Settings/<extension id>/`, read only) and takes that profile's name from `Local State`.
      `BrowserDirectory` uses it for a new browser and for one still called "Browser N"; a name chosen in Help stays.
      Names and start delays are saved in `AppPreferences` (`browser_names`, `browser_start_delays`; not saved before
      4 December 2026, which left the browser list empty). `routine.started` logs the name as `browser`.
    - **The mouse routines** stay exclusive in `ClickController`.
    - **The assessment turn.** `AssessmentTurn` has one holder and a first-come queue.
        - `PageController.turnAllows` holds back graded assessment and certificate steps (`TURN_KINDS`) until the run
          holds the turn. Chapter-quiz steps (`CourseAction.practice`) never wait.
        - The command tells Page Helper `frontAllowed` (false while another browser holds the turn: no notice, no
          focus, no video brought forward) and `practiceInBackground` (several runs: quiz steps go ahead hidden).
        - `followTurn` lets go of the turn after 15 seconds without an assessment, an assessment pass, a certificate,
          an approval or a question for the person.
        - Nothing is asked without the turn (owner request, 5 December 2026). Before each read the controller sets
          `CourseAutomationSession.turnBusy`; while another browser holds the turn, the run neither begins its round of
          assessments (`StartAssessmentPass`, or Automatic's own start) nor asks to start a module (`StartAssessment`),
          so no such approval reaches this computer or a phone. It shows "Waiting for the assessment turn…" and sets
          `wantsTurn`, which queues it; asking (or Automatic starting) claims the turn too, so the turn is held from the
          question through the whole round (`inAssessmentPass`).
    - **Carrying on while waiting.** In "assessment after each module", `CourseAutomationSession` sets aside a module
      whose assessment would open while another browser holds the turn (`deferredAssessments`). It carries on with the
      next module, and comes back (`resumeDeferredAssessments`) once the turn is free.
        - It never counts as finished while an assessment waits.
        - With only assessments left, it queues for the turn.
    - **Stalls in every browser.** `AppServices` runs the five-minute `RoutineInactivityMonitor` for each further
      run too. Each one gets its own warning (`reportInactivity`), sound, notification naming the browser, and
      `stalled` on the phones.
    - **Shared answers.** Each run's answer store is an `AnnouncingAnswerBanks`, which announces every successful save
      on `AnswerBankChanges`. Every other run reading that bank reloads it (`useSharedAnswers`).
        - For SMY, `refreshSavedAnswers` keeps the answers used only in the current attempt on top of the reloaded
          bank.
        - OLP reloads its banks.
9. After a wrong practice-quiz answer the site marks the chosen option "Your Answer" + "Incorrect" and the right option
   with a lone "Correct" badge (live layout, 4 December 2026). The extension reads the badges as separate elements, so
   option text never includes them, and sends the right option as `practiceCorrectAnswer` (extension 1.18.1). Older
   layouts ("Correct Answer" in an option or in a panel below) are still read.

The app uses the Sagar Mein Yog SQLite database in `~/.autopilot/databases/qa/` (bank `sagarmeinyog-v1`; [updating the sources](23_UPDATE_ANSWER_BANK.md)). Approved corrections are saved to that same routine database. SQLite is the only Q&A store (owner decision, 29 November 2026): the app never creates, reads or imports a JSON answer bank, and an existing `~/.autopilot/answer-banks/` folder from an older version is left untouched and unused.

### When a Sagar Mein Yog run stops moving

A run can stop moving for reasons outside the app: an action's reply got lost, the page kept a cut-off script, the player froze. People used to fix this by refreshing the course tab. The app now does that itself, once (`CourseStallRecovery`, called from `PageController`):

1. **Noticing.** Progress is any change in what the page reports: the page, its video position or state, its chapters, links and questions (`CourseSnapshot.progressMarker`). No change for **5 minutes** is a stall (owner decision, 2 December 2026; it was 10 minutes), and a reload happens during normal module navigation (the dashboard, a module page or a video lesson) and in a chapter quiz. It never happens anywhere in a module assessment, from opening it until a navigation page after its result, nor during the assessment pass of a videos-first run. It also never happens while the run waits for you (an approval, a question, a failed result, the profile choice), for a timer (the wait after a click), or is checking saved progress. Those waits restart the clock.
2. **Never in an assessment.** A module assessment's test or result page is never reloaded, and neither is a page with a pending assessment, quiz or certificate action (`CourseAutomationSession.recoveryBlocker`), so nothing is answered or submitted twice. There the five-minute stall alert stays the only response. A stuck chapter quiz may be reloaded (`quizFlow`): the quiz is opened again and answered from the bank.
3. **Reloading.** The app publishes `courseAutomation.reloadPageRequest` (a timestamp). The worker reloads only the run's own course tab, in front or in the background (1.17.0); another sagarmeinyog.com tab is left alone. It replies `smyPageReloaded` with success or a reason (`noTab`, `inactiveTab`, `reloadFailed`). A worker that restarts ignores a request older than 15 seconds, so a reload is never replayed.
4. **Carrying on.** The reloaded page is a new document, so the old document's pending action and blocks are dropped (`pageReloaded`), and the next snapshot is read as a fresh page: the run continues from the step it shows. The extension only acts on an action addressed to the document showing, so no click from before the reload repeats.
5. **Keeps trying.** One reload per stall, with no limit for the run (owner decision, 4 December 2026: carrying on matters most, and the alert's sound only tells you). If the page doesn't come back and move within 60 seconds, that try stops, the five-minute alert rings as before, and the next reload follows after another 5 minutes without progress. (Until then a run reloaded at most 5 times.)

Each step is in the run log: `recovery.reloadRequested` (how long it stalled, time since the last snapshot, the pending action), `recovery.reloaded` or `recovery.reloadRefused` (with the reason), `recovery.pageFound`, `recovery.recovered`, and `recovery.gaveUp` (`stillStalled`, `pageNotFound`, `noReloadReply` or `reloadRefused:<reason>`), each followed by a new try after another stall period.

**The course tab in the background** (owner decision, 3 December 2026). Only answering a quiz or assessment needs the
course tab in front; the extension brings it there itself after a 5-second notice, and everything else runs behind
your other windows. See [in front only for answering](40_CHROME_EXTENSION_ARCHITECTURE.md#course-automation-backgroundjs-authorization-and-transport).

**A hidden or covered tab.** Chrome slows the timers of a tab that is hidden, minimised or covered by another window, after five minutes to once a minute, which made runs look hung between videos. During a run the worker messages the course tab every second (`courseWake`), and the page script reads the page when woken; messages aren't slowed. A tab that doesn't answer has lost its script, and gets a new copy. Each message from the page script to the worker gives up after 30 seconds, so a lost reply can't stop its loop.

### AMC Q&A sync

**The AMC sync section** (desktop sidebar, owner request, 3 December 2026) shows where sync stands (last sync, answers
waiting, run logs waiting, **Sync now**) and every exchange with AMC since the app started, newest first: answers,
each bank's copy, SMY progress, run logs, the Q&A download and signing in or out, each with its time, a short result
and whether it worked (`AmcSyncState.history`, at most 200, kept in memory). Its account rows (sign out,
password, Q&A databases, AMC website, the admin's accounts and machines, run logs) moved there from Settings the same
day, so Settings has no AMC rows.

**Help** (desktop sidebar, above Settings) explains setting up AutoPilot Page Helper in Chrome, Edge and Firefox,
reloading it after an update, what each routine needs from the browser, and common fixes. It shows the bundled and
connected extension versions, opens the extension folder, and copies browser addresses such as `chrome://extensions`
(browsers don't open their own pages from another app).

**The sign-in comes first** (owner decision, 1 December 2026). AMC keeps the Q&A every app uses, so until the app is signed in it shows only the **Sign in to AMC** screen, on Mac, Windows, Linux and Android; nothing about Q&A reaches the network before. The contracts are [the Q&A sync API](../shared/01_QA_SYNC_API.md) and [sign-in and sessions](../shared/04_SIGN_IN_AND_SESSIONS.md).

- **The screen.** `App` (`shared`) asks `amcGate(state)` (`feature:settings` `domain/AmcSignInModel.kt`): **Waiting** until the engine has read the saved sign-in (`AmcSyncState.restored`, so the screen never flashes for a saved one), **SignIn** while there's no account, a new password is required, or the computer has no secure storage, otherwise **Open**. `AmcSignInScreen` (`feature:settings` `ui/`) signs in, offers **Try again** while the computer waits for approval (the password stays in its field on screen only), asks for a new password after a temporary one, says why a session ended (expired, computer removed, account disabled), and on a computer without secure storage says what to install. On desktop it sits in `DesktopFrame`, which keeps the toolbar row's window buttons and dragging. `AmcSignInModel` keeps the requests and the same messages as Settings; each finished request clears the password field.
- **Checking in.** While signed in, the engine syncs every 15 minutes (`AMC_CHECK_EVERY_MILLIS`) even when nothing changed here, so AMC ending the session (password changed or reset elsewhere, computer revoked, account disabled) brings the sign-in screen back within 15 minutes.
- **Offline.** Signed in, the app opens without a connection and syncs when it can. Only **Sign out** (Settings), or AMC ending the session (30 days unused, 90 days after the sign-in, a revoked computer, a disabled account), brings the screen back. The routines, history and Q&A files stay.
- **Platforms.** Desktop as below. Android signs in exactly the same way (see [AMC accounts and machines](#amc-accounts-and-machines)); it has no course routines, so it syncs no Q&A (`NoAmcQaStore`). iOS has no AMC yet and opens as before (`NoAmcSync`, `signInRequired = false`).

- **Signing in.** Email and password go once to `POST /api/auth/app/login`, with this computer's hashed machine ID (see [AMC accounts and machines](#amc-accounts-and-machines)); the password isn't kept. The refresh token is stored only in platform secure storage (macOS Keychain, Windows DPAPI in `~/.autopilot/secure/`, or the Linux Secret Service); the 15-minute access token lives only in memory. On a `401` the app refreshes once (the refresh token rotates, so the new one is saved before it's used; a lost refresh reply is retried once with the same token, which AMC accepts for 60 seconds) and retries; if AMC refuses again, the session is wiped and Settings asks you to sign in again. **Sign out** wipes the token and tells AMC when it's reachable.
- **Order.** For each bank the app first sends its waiting answers (see Uploading), then downloads, so a confirmed answer that differs from AMC reaches the admin's review before AMC's answer replaces it on this computer.
- **Downloading.** For each bank (`smy`, `olp`, `seagull`) whose file is on this computer and complete (see the next section; a missing or partly downloaded file is left to the first download), the app asks for entries after the last revision it saw, 500 at a time, and stores them in that routine's `.db` with `source = 'compass'` (an already-shipped storage value kept from the service's former name, like the `compass_*` columns), under the entry's own `bankName`, `module` and `questionKey` (the file's `qa_questions` identity; an entry whose key doesn't match its question and options is skipped). Each page and its revision cursor (`sync_state` key `amc_revision`; the former `compass_revision` cursor is ignored, so the first sync after the rename downloads every approved entry again) are saved in one transaction. A retired entry removes only what AMC added.
- **AMC is the source of truth** for every approved entry (owner decision, 28 November 2026), whether or not it carries `authoritative: true` (an admin corrected it on the AMC website, or approved a submission; the flag is still read but no longer changes anything). An entry's answers replace every local answer for that `bankName`, `module` and `questionKey`, bundled, learned or earlier AMC rows alike, in the same transaction as the rest of the page. A learned answer removed this way is never uploaded. Local answers stay in use only for questions AMC has no entry for: those learned answers are kept, and the confirmed ones are still uploaded. The question is recorded in the file's `qa_authoritative` table (schema version 3; the name is kept from when only corrections were recorded), which outlives the question row, so:
    - an automatic save (a reference) never replaces the AMC answer and is never uploaded. A practice quiz's own
      feedback is the exception (owner decision, 2 December 2026): the site's correct answer is saved as confirmed, so
      it replaces a wrong answer, an AMC one included, and is uploaded for the admin's review like the next case;
    - an answer you confirm yourself ("Save and continue" or the post-attempt review) that disagrees with the entry is used on this computer and queued for upload like any other confirmed answer, with its own `clientId`. AMC answers `conflict`, which marks it sent, and the admin sees both answers in Q&A review ([disagreeing with AMC](../shared/01_QA_SYNC_API.md));
    - until the admin acts, your answer stays in use: if the same revision of the entry (or an older one) is downloaded again, for example after the cursor is reset, the question is skipped and your answer kept. The app compares the entry's `revision` with the one recorded in `qa_authoritative`. The next newer revision of that entry (the admin changed the answer, approved your submission, rejected it, which also gives the entry a new revision, or touched the entry again) replaces your answer;
    - files from earlier versions, which kept such answers on this computer only (`submit_status = 'superseded'`), are queued for upload once when the file is first opened by this version (metadata flag `superseded_requeued`);
    - if the entry is retired, its AMC answers go and the question is left with no answer, so the routine pauses and asks instead of falling back to the old bundled answer.

    Up to 1.6.1 only `authoritative` entries replaced local answers. So that entries those versions already downloaded follow the current rule, the first open of each routine file by this version clears its sync cursor once (metadata flag `amc_owns_entries`; no answer is touched) and the next sync downloads every entry again.
- **Bank names.** A `bankName` is a plain name, never a file name (`sagarmeinyog-v1`, `oceantg-v1`,
  `olp-apk-01-v1` … `olp-apk-06-v1`, `olp-apk-multi-answer-reference-v1`, `ces-qa-v1`,
  reserved `dgs-elearning-v1`). Up to 1.8.1 they were old JSON or database file names; 1.9.0 renames them in every
  routine file (schema version 5) and in saved routines, and sends only plain names. AMC answers plain names to
  `X-AutoPilot-App-Version` 1.9.0 and later; an old name that still arrives is stored under its plain name
  (`QuestionAnswerBankNames`, `core:persistence`, the contract's table and rule).
- **Keys.** `questionKey` and `answerKey` follow the contract's text rules, implemented once in `QuestionAnswerText`
  (`core:persistence`): lowercasing is plain Unicode lowercasing (Kotlin `lowercase()`), not case folding, so the micro
  sign `µ` stays `µ`. `private/scripts/build_qa_database.py` reproduces the same rules for the files AMC imports
  (Python `lower()`, never `casefold()`), and `QaImportSourceKeysTest` (`shared`) checks every key in them against
  `QuestionAnswerText`. Earlier bundles used case folding, so 15 questions with `µ` had keys the app never
  looked up; schema version 4 repairs the keys in existing user files (see the table below).
- **Uploading.** Learned answers you confirmed yourself (saved with **Save and continue**, or reviewed after an attempt; recorded as `confirmed_at`) get a permanent `client_id` and go up in batches of up to 100, with their file's `bankName`, `questionKey` and `answerKey`. Answers from practice-quiz feedback are confirmed and uploaded too (since 2 December 2026); answers learned before that are not. `pending`, `duplicate`, `already_known` and `conflict` all mark the answer sent, so retries never send it twice. Unreviewed reference captures are never uploaded.
- **When.** At sign-in, at launch when a session is saved, when a routine starts, right before a Sagar Mein Yog graded assessment starts (owner request, 5 December 2026: the start waits for it, at most once a minute; offline, the local answers are used), about 10 seconds after a routine saves a confirmed answer, and on **Sync now**. Network and server failures retry with back-off (2 s, 4 s), `429` waits for `Retry-After`, and a failed sync tries again later (1, 5, 15, then 60 minutes). A sync never pauses a routine; routines keep reading the same files, and both sides wait for each other's short write transactions.
- **Its own namespace.** Every request goes to `/api/apps/autopilot/v1/…` (`KtorAmcApi.NAMESPACE`; [contract 07](../shared/07_AUTOPILOT_API_V1.md)): `auth/login` … `auth/browser-link`, `update/:platform`, `qa/…`, `diagnostics/runs` and the admin's `admin/…`. Only AutoPilot's own sign-ins work there (`403 WRONG_APP` for another app's token).
- **Where.** `AmcSyncEngine` (`feature:home` `domain/amc`) holds the rules; `KtorAmcApi` (with the wire models, `AmcApi` and `AmcQaStore`, in `autopilot:network`, package `com.amc.autopilot.network`) does the HTTP and `SqliteAmcQaStore` (`feature:home` `data/amc`, desktop) the file work; `shared` wires them with the address from the build's `amcUrl` and the `X-AutoPilot-App-Version` SemVer identity. Settings sees only the `AmcSync` contract in `feature:shared`.

### Q&A copies (the account's differences)

The contract is [Q&A copies and review](../shared/06_QA_COPIES_AND_REVIEW_API.md). After each successful sync, `AmcSyncEngine.sendCopies` takes each complete bank's **differences**: answers in the file that AMC doesn't hold for their question (`SqliteQuestionAnswerStore.differences`: rows whose `source` isn't `compass` and whose `answer_key` isn't among the question's AMC answers), confirmed ones first, at most 10,000. Each carries `kind`: `confirmed` (`confirmed_at` set), `learned` (`source = 'learned'`) or `automatic` (anything else, such as answers an old bundled file left). A fingerprint of the differences (SHA-256, `sync_state` key `amc_copy_fingerprint`) says whether they changed; a changed set is sent at most once an hour a bank (`amc_copy_sent_at`), in parts of 500 under one copy id with `PUT /api/qa/banks/:bank/copy`. AMC replaces the account's previous copy when the last part arrives. An AMC without copies (`404`) or any failure just waits for a later sync. Differences outside the contract's limits (for example more than 12 options) aren't sent.

### SMY progress (each profile's summary)

The contract is [SMY progress](../shared/08_SMY_PROGRESS_API.md) (owner decision, 1 December 2026): the admin and the
AutoPilot reviewers see every Sagar Mein Yog profile combined on AMC. After each successful sync,
`AmcSyncEngine.sendSmyProgress` asks `RepositorySmyProgressOutbox` (`feature:home` `domain/amc/SmyProgress.kt`)
for each `sagarmeinyog:` profile's summary (`smyProfileSummary`, `smyModules`): per module with at least one record
(matched to the catalogue by `smyModuleOf`, so "Module 1: Emotional Wellness" counts as Emotional Wellness):
- videos: of the module's videos (`SMY_MODULE_VIDEOS`: 16, Physical Wellness 24, Social Wellness 20), the ones its page
  shows finished (`module-counts` records, written by `CourseAutomationSession.recordModuleCounts`; the page lists only
  its open chapter, so it never tells the total; counts only grow), never fewer than the lessons this computer watched;
  a "module videos completed" record counts as all done;
- quizzes: completed of the page's quiz count, and `quizAnswersLearned`, the answers its practice quizzes taught or
  corrected (`quiz-learned` records);
- the assessment: passed when any attempt passed, the best score, and `assessmentAttempts` (result pages seen);
- whether this computer saved the certificate. `checkedAt` is the newest record, so an old progress check never hides
  newer progress.

A certificate is copied, never moved: `DownloadsCourseCertificateStore` takes the PDF Chrome saved in Downloads after the
click (never one already used, or the same as another module's), checks that it is whole, writes it beside its final
name and only then renames it; Chrome's file stays. The runner waits 45 seconds (5 minutes while Chrome is still
writing a `.crdownload`), asks for it again up to three times, then asks the user; one that arrives late is still
saved.

At the end of a run with automatic certificates, once all ten assessments are passed, the routine checks that the
profile's folder holds all ten certificates and records the check (`certificates-check`), naming any that are missing;
the progress then goes to AMC with each module's certificate.
Nothing else is sent: no page text, attempt details, time spent or DGS records. Profiles whose summary fingerprint
changed since it was last sent (`~/.autopilot/settings/smy-progress-sent-amc.json`, `FileSmyProgressSentStore`) go with
`PUT …/smy/profiles`, 20 a request. Every saved progress record (`NotifyingCourseProgressRepository.smySaved`: each video
end, module count, quiz result, learned answer and assessment result) asks for a sync about a second later
(owner decision, 2 December 2026). A failure or an AMC without it (`404`) waits for a later sync; it never stops a sync or a
routine. Desktop only, like course routines.

### Q&A databases: the first download

No Q&A database ships with the app (owner decision, 29 November 2026): all Q&A lives on AMC for signed-in users.
`shared/src/jvmMain/resources/` has no database (`QaSqliteOnlyTest` checks it), and nothing seeds, merges or checks a
bundled file. Desktop only: Android has no course routines, so it downloads nothing.

- **Automatic** (owner decision, 1 December 2026). The engine downloads every missing or unfinished file by itself: right
  after a sign-in that leaves sync usable, right after a temporary password is changed, and at start with a saved
  sign-in (so a cancelled, failed or interrupted download carries on). Nothing is asked. **AMC sync (desktop sidebar) →
  Q&A databases** shows the progress, **Cancel**, and **Continue download** for a download that stopped. The old
  Download now / Later offer and its stored answer (`AppPreferences.qaDownload`, key `qa_download_choice`) are no
  longer used; the key is still read so older settings load.
- **The download** (`AmcSyncEngine.downloadQaDatabases`). For each bank whose file isn't complete, it creates the
  file if missing (`SqliteQuestionAnswerStore.createForDownload`: `QuestionAnswerSchema.create` writes the full
  version-5 schema into `.<name>.creating.tmp`, which is then moved into place, so a half-written file is never used)
  and asks the entries feed from the file's cursor (revision 0 for a new file) in pages of 1,000, the contract's
  largest. Entries carry the question, options (by position) and accepted answers with the file's own keys, so each
  page is applied exactly like a sync page: one transaction with its cursor. The bank's last page (`hasMore: false`)
  also writes `cosmos_download_complete = '1'` in that transaction; a bank AMC doesn't know (`404`) is marked
  complete and stays empty. Settings shows the progress (databases ready, entries so far, the current bank) and
  **Cancel**. A cancel, a failure (offline, server trouble, sign-in needed) or quitting the app leaves every saved
  page in place; **Continue download** carries on from the cursor. Measured against a local fake feed: 58,200 entries
  in 60 pages took about 2 seconds of app and file work on an Apple-silicon Mac, writing about 45 MB; the real time
  is mostly the network (roughly 50 MB of JSON).
- **"Downloaded".** Each routine file's `metadata.qa_source` says where it came from (`QuestionAnswerOrigin`,
  `core:persistence`):

    | File | `qa_source` | Course routines |
    | --- | --- | --- |
    | Missing | (none) | Refuse to start |
    | Created by the first download | `cosmos` (the shipped name), no `cosmos_download_complete` | Refuse to start (partial) |
    | Downloaded completely | `cosmos` and `cosmos_download_complete = '1'` | Use it |
    | Seeded by an earlier version from its bundle | `bundled-legacy` (written the first time this version opens a file without `qa_source`) | Use it, signed in or not |

  Course routines (Sagar Mein Yog, OLP and Seagull; DGS uses no bank) check their bank's file when they
  start (`CourseAnswerBankStore.databaseReady`, a file check and one small read, remembered once usable) and refuse
  with "Download the Q&A databases first, in AMC sync."; the app shows it in a dialog
  with **Open AMC sync**, which opens Settings. Click and scroll routines are unaffected. Normal sync works only on
  usable files, so it never creates a file or fills a partial one, and nothing is ever deleted or re-created to
  "download again".
- **Updating an existing installation.** Its files are already there, so nothing is downloaded: they are marked
  `bundled-legacy` and keep syncing as before, from their own cursor, with every learned answer kept.
- **The developer tool.** `python3 private/scripts/build_qa_database.py` still builds `private/qa/smy.db`, `olp.db`,
  and `seagull.db` from the reviewed sources, for AMC's `npm run qa:import`; they are never
  packaged.

### AMC accounts and machines

AMC accounts are made only by the admin, and each works only on computers the admin approved. The contract is [accounts and machines](../shared/03_ACCOUNTS_AND_MACHINES_API.md).

- **This computer's ID.** Sign-in sends `machineId`, the lowercase hex SHA-256 of `autopilot-machine-v1:` plus the computer's own identifier (macOS `IOPlatformUUID` from `ioreg`, Windows `MachineGuid` from the registry, Linux `/etc/machine-id`, Android `ANDROID_ID`), and `platform`. The raw identifier never leaves the computer, and neither it nor the hash is logged. `MachineIdentity` (`feature:home` `domain/amc`) hashes; `DesktopMachineIdentifier` and the Android source (`shared` `platform/MachineIdentifier*.kt`) read the identifier.
- **Approval.** A computer the admin hasn't approved gets `MACHINE_PENDING`: the sign-in screen says it's waiting and offers **Try again** (the password stays in its field on screen only). `MACHINE_REVOKED` and `ACCOUNT_DISABLED` at sign-in, or later on any request or refresh, end the session and the sign-in screen says why.
- **Temporary passwords.** After signing in with one (`mustChangePassword`), the app stays on the sign-in screen until the new password is chosen there (`POST /api/auth/app/change-password`, at least 12 characters; neither password is kept). A `PASSWORD_CHANGE_REQUIRED` answer later shows the same form.
- **Open AMC.** Signed in, **Open AMC** asks `POST /api/auth/app/browser-link` once and opens the returned one-time link in the default browser (`java.awt.Desktop` on desktop, an `ACTION_VIEW` intent on Android). The link is accepted only on the same site as the AMC address, and is never logged, shown or kept.
- **Admin pages.** Only for the admin (`role` `admin`, kept with the session): **Settings → Accounts** (search, filter, create with a machine limit of 1 to 20 and a temporary password shown once with **Copy**, edit name and limit, disable or enable, reset password) and **Settings → Machines** (waiting computers first, approve or revoke; a `409` explains the account's machine limit). `AmcAccountsViewModel`, `AmcMachinesViewModel` and their screens are in `feature:settings`; they use only the `AmcAdmin` contract in `feature:shared`, which the engine implements. Writes are sent once, never retried, so a lost reply can't create an account twice.
- **Android.** Signs in like a computer (`shared` `platform/AmcSyncFactory.android.kt`): `KtorAmcApi` with Ktor's Android engine (the client lives in `feature:home` `src/jvmAndAndroidMain`, compiled into both the desktop and Android builds), the device label "AutoPilot on Android", `ANDROID_ID` hashed as above, and the refresh token sealed by `AndroidKeystoreSecretBackend` (`core:persistence`): a random AES-256-GCM key in the Android Keystore (alias `autopilot_amc`) encrypts it into `files/secure/amc-refresh-token.bin` in the app's private storage, written to a temporary file and moved into place. The phone counts towards the account's machine limit, and syncs no Q&A.

### Routine run logs (diagnostics)

Every routine run, of every kind (click, multi-point, scroll and click, Sagar Mein Yog, DGS and OLP), is logged so stuck runs (Chrome needing a refresh, a video that never plays) can be diagnosed. The contract is [diagnostics and downloads](../shared/02_DIAGNOSTICS_AND_DOWNLOADS_API.md).

- **The file.** `~/.autopilot/logs/runs/<YYYY-MM-DD>/<runId>.jsonl`: a `run.start` header (routine kind, name, numeric settings, app version, OS), one `event` per line (`seq`, `level`, `source`, `event`, flat `data`), and `run.end` (outcome, event count, duration). `FileRunLog` (`shared` `data/`) writes it as the run happens and flushes at least twice a second, and at once on an error, so a hang or crash still leaves the log. Folders older than 30 days are deleted at start-up. Refused starts (Chrome not connected, extension out of date, no Accessibility access) are logged as short `NotStarted` runs.
- **What is logged.** Routine steps as reason templates (the status line with quoted text, names and numbers removed), every action sent to the page (kind, request, element id, label up to 40 characters), decisions (approvals, attention, manual answers, failures), answer lookups by `questionKey` and hit or miss, pauses and safety stops, the stall monitor, alerts, bridge connect/disconnect/problems, message types and sizes (the first of each type, then a summary every 5 seconds), silences over 5 seconds, every published command (size and action), and video state changes (paused, ended, `readyState`, `networkState`, error code, muted, buffering) with a heartbeat every 5 seconds that warns when a playing video's time stops moving. Clicks are sampled: the first ten one by one, then a count every 5 seconds. Extension 1.15.24 reports the player state for this (state only); 1.16.0 adds why a play request failed (`problem` on `extension.ack`: `notAllowed`, `notSupported`, `aborted`, `playFailed`, `pausedAgain`), script injections and the stall recovery's steps.
- **Privacy.** `RunLogSanitizer` (`feature:shared`) runs on every line before it is written: strings become one line of at most 200 characters (labels 40), URLs, e-mail addresses, tokens, user folders and the computer's user name are replaced, and strings under keys that name page text, questions, answers, titles, accounts, paths or course names are dropped.
- **Upload.** Only while signed in to AMC: after each run ends, and at start-up for runs not yet sent, `AmcSyncEngine.uploadRunLogs` sends each finished run (never the open one) as gzipped JSON to `POST /api/diagnostics/runs`, at most 50,000 events (the first 49,000 and last 1,000, marked `truncated`) and 10 MB. `RunLogUploadBody` re-checks the contract's shape rules (only its fields, flat `data` of at most 50 keys, rising `seq`, length limits). `stored` and `duplicate` write a `<runId>.sent` marker; a `400` or `413` writes `.rejected` so it isn't resent forever; failures retry later with back-off and never touch a routine. **AMC sync (desktop sidebar)** shows how many are waiting and **Open logs folder**.

### Update check

At start-up and when Settings opens, the desktop and Android apps ask AMC's public `GET /api/app/<platform>` (no sign-in) for the newest published build. `newerUpdate` (`feature:shared` `update/`) offers it only when its build number is higher than this build's (the Git commit count in the version): then **Settings → About** shows "Update available: <version> (<build>)". A failure, `404` or a missing build number shows nothing.

**In-app update** (desktop and Android, since 1.23.0; owner decision, 5 December 2026; contract in `shared/02_DIAGNOSTICS_AND_DOWNLOADS_API.md`, "In-app update"). `AppUpdater` (`feature:shared` `update/AppUpdater.kt`) wraps the check: signed in, it asks AMC's `GET …/update/<platform>/file` for the release's file, size and SHA-256, downloads `GET …/update/files/<version>/<file>` through `AmcRequests.download`, and keeps the file only when the size and hash match (otherwise it is deleted). It downloads automatically unless **Download updates automatically** is off. **Install** waits until nothing runs: `AppServices.appUpdate` passes a `busy` flow that is true while a click routine runs, any browser runs, or a start waits. **Install updates automatically** (off by default) installs without the tap. Each platform's `UpdatePlatform` installs:

- **Desktop** (`DesktopUpdates.kt`): the file goes to `~/.autopilot/updates`. Install writes a helper script there, starts it, and closes the window normally (`DesktopQuit`). The helper waits for the app's process to end, then installs. Windows runs `msiexec /i … /passive /norestart`, which asks for an administrator's approval, and reopens AutoPilot from its Start menu shortcut. macOS mounts the DMG and replaces the running `AutoPilot.app` (`.updating`/`.old` swap). Linux runs `sudo -n /usr/bin/apt install`, then `pkexec apt-get install`, which asks for the password; the VMs' password-free sudo rule covers only the build folder. A failure is written to `install-result.txt` and shown in About at the next start. A development run (not under `Program Files\AutoPilot`, an `.app` or `/opt/autopilot`) says it can't update itself.
- **Android** (`AndroidUpdates.kt`): the APK goes to the app's `files/updates`. Install checks `canRequestPackageInstalls` (if not allowed, it opens the setting), then hands the APK to a `PackageInstaller` session. `UpdateInstallReceiver` shows Android's "Update AutoPilot?" confirmation and keeps a failure for About. It needs `REQUEST_INSTALL_PACKAGES`, and the APK must carry the release signing key.

Signed out, not allowed to download, or failing, About shows why, with **Try again** and **AMC page** (the Downloads page). iPhone keeps the plain check. The update also shows outside About (owner request, 5 December 2026): on desktop a sidebar entry above Help (`updateSidebarItem`, labelled by `updateLabel`: "Downloading 42%", "Install 1.23.4"), on the phone an icon in Home's top bar (`UpdateTopBarButton`, with a dot once it is ready or failed). Both open `UpdateWindow` (`presentation/update/`), which shows the same `UpdateRow` as About.

### DGS E-Learning

`DgsSession` reads DGS e-books (dgsstcwlms.aduacademy.in) until the study-time target:

- It opens the course chosen in the app's popup, scrolls each page slowly (at least 30 seconds a page), watches videos to their real end, and presses Next. When the book is finished and time remains, it starts again from the first page.
- Course links and the e-book's Next button: the extension first makes a plain in-page click and waits up to 5 seconds for the page to change. Only if nothing changes does it use Chrome-native input through the `debugger` permission, attached only for that request, and keeps using it for that kind of click for the rest of the page (1.18.0, owner request, 3 December 2026: the plain click avoids Chrome's "debugging this browser" bar).
- The run binds the DGS tab selected when it starts and then runs there in the background too.
- Active study time is saved per DGS user and course in `autopilot.db`. It's an estimate, separate from DGS's official credit. Login, verification, unsupported videos and pages that don't change pause the run.
- A DGS page that sends nothing for 4 seconds pauses the run ("Waiting for the DGS page"). After 20 seconds
  (`DgsSession.SILENT_PAGE_MILLIS`) the run asks you to click a link inside the DGS page, such as E-BOOK. A tab
  that was open while Chrome or the extension restarted keeps an old copy of `dgs-elearning.js` that can no longer
  reach the extension; following a link loads a fresh copy. The message never suggests reloading the tab, which
  upsets DGS (owner, 18 December 2026).

## 10. Scroll and click, step by step

This mode scrolls to the bottom, clicks the spot you picked, waits for the page to change, and repeats. The app makes the click, through the operating system, so it works on any page element. The logic is in `ScrollClickRun`, and `PageController` wires it up.

### Starting

1. **Picking:** in the routine's editor, press **Pick steps on screen** and press F7 over each spot to click at the bottom, in order. These are the routine's `points`, edited with the same step rows as a multi-point click: name, wait, spot and button. At the bottom, the first step waits its own wait after the page settles; each later step waits after the click before it, and nothing is clicked while Chrome isn't in front. A routine saved with a single `point` reads it as one step.
   A step can instead be a **button text** (`ClickPoint.text`). Then the app sends `clickText` with a new `clickRequest` number; every frame looks for a visible, enabled button or link with that label; `background.js` has the best match clicked once (a scripted click, found again at the moment of clicking) and reports `textClicked` with the request number. The run waits up to 30 seconds, counting only while Chrome is in front, then stops with "a button wasn't found". The pointer isn't moved for these steps.
2. **Checks:** `PageController.start()` needs the extension connected and input permission, and `ClickController` only calls it when no routine is running. If something's missing, it shows the reason and doesn't start.
3. **State:** it sets the activity and `isScrolling` *before* launching, so a second press can't start a second run, then publishes with `autoRun: true`.
4. **Chrome comes forward:** `bringToFront("Google Chrome")` runs `open -a` on a Mac, and calls `SetForegroundWindow` on the most recent Chrome window on Windows.

### One round

```mermaid
flowchart TD
    A[Start of round: scrolling on] --> B{Any safety stop?}
    B -->|Yes| Z[End run and record it]
    B -->|No| C{Page reporting?}
    C -->|No| C1[Reading the page] --> B
    C -->|Yes| D{Video?}
    D -->|Playing| D1[Playing a video<br/>hold resets] --> B
    D -->|Needs play| D2[Press play<br/>hold resets] --> B
    D -->|None| E{Chrome in front?}
    E -->|No| E1[Bring Chrome to the front<br/>hold resets] --> B
    E -->|Yes| F{At the bottom?}
    F -->|No| F1[Scrolling<br/>hold resets] --> B
    F -->|Yes| G{Held for 2 seconds?}
    G -->|No| G1[Reached the bottom] --> B
    G -->|Yes| H[Scrolling off, click the spot]
    H --> I{Last round?}
    I -->|Yes| Y[Finished]
    I -->|No| J{Page changed?}
    J -->|Yes| A
    J -->|No, 15 seconds| X[Stop: page unchanged]
```

The status line in the app shows the phase names above.

**Why it waits 2 seconds at the bottom:** pages often load more content as you reach the end. If the page grows, it's no longer at the bottom, the timer resets, and scrolling carries on. Infinite feeds therefore never trigger a click.

**Why it clicks on a fresh reading:** the decision to click uses the latest report with no wait in between. On top of that, `background.js` tells the app the moment Chrome loses focus (`windows.onFocusChanged`) instead of waiting for the next tick. Both reduce the chance of a click landing in another app.

### How "at the bottom" is worked out

The frame doing the scrolling runs `readPage()`. It counts as at the bottom when all of these hold:

- `document.readyState` is `complete`, so a loading page doesn't count. After 15 seconds it stops waiting, so a stuck iframe can't hold a run forever.
- `scrollTop + clientHeight` is within 2 pixels of `scrollHeight`, or there's nothing to scroll, or scrolling hasn't moved the page for 3 seconds. That last check covers pages that report more content than they let you reach.

If no frame scrolls, the top frame reports instead.

### How "the page changed" is worked out

Each frame's `readPage()` also hashes its address, page height, text length, up to 200,000 characters of text, and its image addresses. `background.js` combines every frame's hashes into one **signature**, because many pages keep their content in an iframe while the top frame never changes. The app gets a single hash, never the address, text or images.

After a click, the page counts as changed if any of these is true:

- The signature differs.
- The page is no longer at the bottom.
- A video has started.

If none happens within 15 seconds while Chrome is in front, the run stops with "the click didn't change the page", rather than clicking a dead end up to the round limit. Time with Chrome in the background doesn't count.

---

## 11. Videos, step by step

With **Stop for videos** on, `content.js` does this on each tick (`checkVideos`):

1. **Find videos worth watching.** It skips `loop` videos, muted autoplay videos, live streams and hidden ones, because those are decoration or never end.
2. **Notice when one is reached.** An `IntersectionObserver` fires when a quarter of a video is on screen. The video is remembered as reached, so a fast scroll past it still stops for it.
3. **Handle the first reached video that isn't done:**

| Video state | What happens | Reports |
| --- | --- | --- |
| Already playing | Wait | `playing` |
| Finished | Move to the next video | |
| Not started yet | Centre it and call `play()` | `playing` |
| Started, now paused | Leave it alone, because pausing is your choice | `needsPlay` |

(That table is Scroll and click's `content.js`. Sagar Mein Yog videos are handled by the app, below.)

4. **If no real video needs anything,** look for a play button ([below](#pictures-with-a-play-button)).

`background.js` combines all frames into one state, and turns scrolling off for the page while it's anything but `none`. The app sees the same state in the `page` event and won't click. Moving the pointer doesn't end the run while a video plays, so you can use the player's controls.

**A finished video** means `ended` is set, or playback is within 0.5 seconds of the end, because some players pause just before it. A video that starts playing again counts as playing again, which covers players reusing one element for several clips.

**Speed:** the code never changes playback speed and never seeks.

### Sagar Mein Yog videos

The app decides; `course-automation.js` carries out one `play` action at a time:

- **Paused or not started:** press the player's own Play or Resume control if it has one, otherwise call `play()`. If `play()` is refused, or the video pauses again within 150 ms, the failure is reported with its reason, and the app retries every 5 seconds. A `notAllowed` refusal (Chrome's autoplay rule) shows "Chrome blocked sound. Click the course page once."
- **"Playing" but its time doesn't move for 20 seconds** (a stalled stream or player): the app sends `play` with `restart`, and the page pauses the video and plays it again, at most once a minute per video. If that doesn't help, the stall recovery reloads the page.
- **A replaced player:** each tick reads the page again and gives elements new ids, so a play request for an element that's gone fails and is retried on the new one.
- **Videos in another site's frame** are seen (state only) and `play()` is tried there.
- **Muted only when Chrome refuses sound** (Page Helper 1.19.1, owner decision, 4 December 2026: carrying on matters most). A reload forgets your click on the page, and Chrome then refuses `play()` with sound (`notAllowed`), so after a phone refresh or a stall reload the video used to stay paused. Now the page tries once more and then plays the video muted, which Chrome always allows. A video muted this way still counts as the course video (not a muted background loop). Sagar Mein Yog still never uses Chrome's debugger to click (owner decision, 2 December 2026). Until 1.19.1 muting was never used.

### Chrome's autoplay rules

Chrome can refuse to start a video with sound unless you've interacted with the site. A refusal shows "Press play on the video in Chrome", and the run waits for you. Clicking once on the page before starting makes this less likely.

### Pictures with a play button

Many players show a picture and a button, and only create the `<video>` once it's pressed. Until then there's nothing to play. So when no real video needs attention, `pressPlayControl` looks for a control that:

- is on screen, visible, and at least 16 pixels in size
- has a label, title, class or ID that looks like *play* (for example `big-play-button`)
- doesn't look like pause, stop, next, previous, again, all or playlist

It presses that control **once**, so an ended video isn't started over, and holds the page for 8 seconds while the player loads. If no video appears, scrolling carries on.

This is a scripted click, so **some players ignore it**, and Chrome's autoplay rules can still apply. In that case, press play yourself when the page stops. It's also the only click the extension makes without a key press, and only in a run you started with the switch on.

---

## 12. Every way a run can stop

| Trigger | Routine | Scroll and click | Recorded as |
| --- | --- | --- | --- |
| Limit or last round reached | Yes | Yes | Finished |
| Stop button or F6 | Yes | Yes | Stopped by you |
| F9 | No | Yes | Stopped by you |
| Pointer in a screen corner (within 4 pixels) | Yes | Yes | Stopped at a screen corner |
| Pointer moved by hand (more than 3 pixels from where the app put it) | With fixed points | After a click | Stopped because you moved the pointer |
| Accessibility turned off | Yes | Yes | Input permission was turned off |
| Click couldn't be sent | Yes | Yes | A click couldn't be sent |
| Page unchanged for 15 seconds | No | Yes | The click didn't change the page |
| Chrome closed, or the extension turned off | No | Yes | Chrome closed or the extension was turned off |

**Pointer-moved details:**

- A routine that clicks at the pointer never has this stop, since the pointer is expected to be yours.
- Scroll and click has it only after its first click, and it doesn't apply during a video or while waiting for Chrome. If you moved the pointer during those, the check restarts after the next click.

The corner and pointer-moved stops can be turned off in Settings. A routine cancelled during its countdown isn't recorded, because nothing ran.

---

## 13. What gets saved, and where

On desktop, everything is in `~/.autopilot/` (`%USERPROFILE%\.autopilot\` on Windows), owned by `DesktopDataPaths`. Installers and updates never touch it.

| Path | Holds | Format |
| --- | --- | --- |
| `settings/app_preferences.preferences_pb` | Theme, palette, hot keys, safety switches, keep-display-on, alert sounds | DataStore, separate keys |
| `settings/page_helper.preferences_pb` | Chrome routine settings kept from the page helper era | DataStore, one JSON document |
| `routines/routines.preferences_pb` | Routines and the selected one | DataStore, one JSON document |
| `history/run_history.preferences_pb` | The newest 200 runs | DataStore, one JSON document |
| `databases/autopilot.db` | Saved course progress: user profiles, lessons, videos, assessment results, DGS study time | Room (`AppRoomDatabase`, schema version 1) |
| `databases/course-progress.db` | The older progress database. Imported into `autopilot.db` on its first open and kept as a backup | SQLite |
| `databases/qa/` | One writable Q&A database per routine (AMC entries and learned answers), created by the first download or kept from an earlier version; `metadata.qa_source` says which. Older files are upgraded in place after a `<file>.before-v<version>.bak` copy; version 4 recomputes every stored `question_key` and `answer_key` with the app's rule, merging a row into a correctly keyed duplicate (learned answers win over bundled, AMC entries recorded in `qa_authoritative` over both); version 5 renames old file-name banks to plain names (`sagarmeinyog-ver-1.0.json` → `sagarmeinyog-v1`, `ces_qa.db` → `ces-qa-v1`, the Q&A sync contract's table) in `qa_questions` and `qa_authoritative`, merging the same way; version 6 adds `qa_answers.origin_kind` and `origin_name`, where a learned answer came from (a chapter quiz, an assessment's review, a phone or the browser, and which quiz or assessment), sent to AMC as the submission's `origin` | SQLite (`PRAGMA user_version` 6) |
| `extensions/chrome/` | The unpacked Chrome and Edge extension, rewritten at every start | Files |
| `extensions/firefox/` | The same extension with Firefox's manifest, rewritten at every start | Files |
| `logs/` | Debug-run logs (Windows debug launcher) | Text |

The window's size and position are stored separately, in Java Preferences under `com/amc/autopilot/window`.

`DesktopDataPaths` moves older files from the top of `~/.autopilot` into these folders before their stores open, and never overwrites an existing file. Absent or unknown saved values fall back to defaults, and unreadable documents are treated as empty. A first install has no routines until the user creates one (owner decision, 5 December 2026); later installs and updates read the saved ones. Each routine database is copied only when its private copy does not yet exist.

**Routine files** (import and export of `.autopilot.json` files) were removed on 4 December 2026 at the owner's request: nobody used them.

**Uninstalling:**

- **macOS:** delete `/Applications/AutoPilot.app`. To clear the permission entry, run `tccutil reset Accessibility com.jagdeep.autopilot`.
- **Windows:** uninstall AutoPilot in Settings → Apps.
- **Data and extension:** both platforms keep `~/.autopilot` until you delete it, along with the extension in `chrome://extensions`. Delete those too only if you want your routines, history, progress and answer banks gone.

---

## 14. Screens, ViewModels and navigation

Every tab follows the same pattern:

```text
Screen  →  sends user events     →  ViewModel  →  Controller or store
Screen  ←  renders one UI state  ←  ViewModel  ←  flows
```

- **Screens** receive a ViewModel and callbacks, and do no I/O.
- **ViewModels** expose one `StateFlow` of immutable state.
- **Entry providers** (`*NavEntries.kt`) build the ViewModels from what `AppNavHost` passes in, so features stay independent.
- **Controllers outlive screens.** Leaving a tab destroys nothing that matters to a run.

| Tab | ViewModel | Notes |
| --- | --- | --- |
| Routines | `HomeViewModel` | Rechecks permission every 2 seconds while it's missing, so allowing it in System Settings shows up by itself |
| Routine editor | `RoutineEditorViewModel` | Holds the draft and pointer capture, with a section for each kind of routine. Its route holds only the routine's ID, or the kind of a new one |
| Activity | `ActivityViewModel` | Shows history, and asks before clearing it |
| Settings | `SettingsViewModel` | Rejects a hot key already in use, and shows the extension's setup, versions and connection, and alert sounds (the Q&A database folder opens from a routine's options) |
| Running routine | `HomeViewModel` (shared with Routines) | `RunningRoutineScreen`: live status, approvals, the current module and question, progress and the routine's options while it runs. Back leaves the run going |

Desktop uses `DesktopShell` in `shared`, laid out like Android Studio: a toolbar (the page header; routines are started and stopped on the Routines page, the running page or with the hot key) in the title bar row, a narrow icon strip for the pages, the page in a rounded panel, and a status bar. `ShellModel` feeds the toolbar from the same `ClickController` and routines as the Routines page, so both always agree. Pages change with a fade. Phones use `TopLevelPager` with swiping, though the app itself is desktop-only for now: Android and iOS show "Desktop only for now".

---

### Developer mode's live log

With **Developer mode** on in Settings, Activity gains a **Live log** view, next to **Runs**. It shows each step as it happens, with millisecond times:

| Source | Logged by | Examples |
| --- | --- | --- |
| Chrome | `PageController` | Extension connected or not, every command sent (`→`, raw JSON, only when it changes), every message heard (`←`, raw JSON) |
| Routine | `ClickController`, `PageController` | Started, refused and why, phase and round changes, pauses, ended with the outcome |
| Click | both runners | Each click, and where |
| Keys | both runners | Each hot key pressed, and what it did |
| App | `AppServices` | Developer mode on, Chrome brought forward, display kept on or released |

The log is `LiveLog` in `feature:shared`, implemented by `MemoryLiveLog` in `shared`. It keeps the newest 500 entries in memory only, never saved or sent anywhere. Recording happens only while the switch is on, and the `log { }` helper doesn't even build the text otherwise. **Pause** freezes the view for reading, **Copy** puts the whole log on the clipboard, and **Clear** empties it.

## 15. Privacy and security

**One outside connection: AMC.** The app needs an AMC sign-in before it can be used (since 1 December 2026), so its first screen sends your email, password (once, never kept) and the hashed ID of this computer or phone to AMC over HTTPS. Apart from that, the update check and the in-app update's download, the app and extension contact nothing but each other on this computer. Signed in, the desktop app talks to AMC only about Q&A banks: it downloads approved answers and sends the answers you confirmed, with their question, options, module, times and the app version, plus the sanitised run logs, the hashed ID of this computer for the admin's approval and, for the admin only, account administration. There's no analytics or telemetry. See [AMC Q&A sync](#amc-qa-sync) and [AMC accounts and machines](#amc-accounts-and-machines).

**What reaches the app from a page:**

| Sent | Not sent |
| --- | --- |
| A clicked or found control's label, up to 40 characters, which developer mode's log also shows | Page text in general |
| On sagarmeinyog.com and DGS: course, lesson and video state, and on an assessment page the question, its options and the counter, to match against your answer bank | Anything from other sites |
| Whether Chrome is in front, the page is at the bottom, and a video is playing | Page addresses |
| Hashes for spotting a change | Passwords, form contents, anything you type |

**What's stored:** routine names and screen positions, timings, run counts and stop reasons, and your settings. History doesn't record screen contents or the page you were on. Nothing here is encrypted, as none of it is meant to be secret.

**Clicking without a key press:** routines, Scroll and click runs and the course routines act on their own once you start them. Routines and Scroll and click click whatever is at the screen position; course routines act only on their own sites. Stop works at any time.

**Use on courses and tests:** Sagar Mein Yog automation answers assessments only from an answer bank you supply, on exact matches; it never guesses, uses AI or retries a failed attempt by itself. In **Manual** and **Review approvals** modes you approve starts and submissions; **Automatic** acts on your behalf for the run you started. DGS study time is a local estimate, not DGS's official record. Use the course routines within the rules of the course you're taking.

---

## 16. Build, install and release

One command builds, installs and tests on each machine; see [one-command builds](20_ONE_COMMAND_BUILDS.md):

```shell
./dev run mac       # this Mac: build, install to /Applications
./dev run legion    # Windows laptop: build the MSI from Git, install, check
./dev run all       # every desktop machine
./gradlew :desktopApp:run                # run from source
```

- **Versions:** the visible version is `<major>.<minor>.<patch> (<commit count>)`, computed in the root `build.gradle.kts` (phones derive it from `MobileBuildInfo.BUILD_IDENTITY`); for example `1.1.0 (131)`. The commit is not shown (owner request, 5 December 2026). The technical SemVer identity is retained separately as `<release>+build.<count>.g<commit>`. Packages use `<major>.<minor>.<commit count>` so each commit updates an installed app in place. The extension has its own version in `manifest.json`.
- **Packages:** `desktopApp` builds the DMG, MSI and DEB (`:desktopApp:packageRelease<Format>`). Legion, the home server and its VMs build only from Git.
- **Publishing:** `./dev version patch|minor|major` tags and pushes a release, then runs `./dev publish`: DMG and APK on this Mac, MSI on Legion, DEB on the Mac's Linux VM, copied with their SHA-256s to the home server's AMC downloads folder and listed in its `manifest.json` (see [publishing a release](20_ONE_COMMAND_BUILDS.md#publish-a-release-to-amc)).
- **Windows and Smart App Control:** the build makes the MSI install and run with Smart App Control on. It ships the JDK's signed runtime files, starts the app through the signed `javaw.exe`, and removes jpackage's unsigned installer helper ([installer fixes](../common/08_FIX_WINDOWS_INSTALLER.md)). The packages aren't code-signed, so SmartScreen and Gatekeeper may still warn.

**After installing a new build:**

1. Allow Accessibility again if asked, or if clicks do nothing (macOS).
2. Press reload on the extension in `chrome://extensions`. The app has already written the new files.
3. Refresh any open course page.

Only one copy can hold the port, so quit the installed app before running from source.

---

## 17. Testing

```shell
./gradlew jvmTest verifyFeatureModuleBoundaries
DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer ./gradlew iosSimulatorArm64Test   # common tests on iOS
```

| Level | Examples | Covers |
| --- | --- | --- |
| Logic with fakes | `ClickRunTest`, `ClickControllerTest`, `PageControllerTest` | Run behaviour, safety stops, timing on a virtual clock |
| Storage | `PreferencesRoutineRepositoryTest`, `ActivityTest` | Saving and reading back |
| Link | `JvmLocalBridgeTest` | Long polling and header checks |
| Screens | `*ScreenUiTest`, `HomeScreensUiTest` | What each state shows. Set `UI_TEST_SHOT_DIR` to save images |
| Wiring | `AppWiringTest`, `BrowserExtensionTest`, `QaSqliteOnlyTest`, `QaImportSourceKeysTest` | Registration, extension ID, port agreement, permissions; no packaged Q&A database and nothing created without a download; keys of the files AMC imports |
| Browser | `shared` `integration/` (`LiveChromeExtensionTest`, `LiveCourseAutomationTest`, `LiveAssessmentPracticeTest`, `ProgressCollectorBrowserTest`, `DgsCollectorBrowserTest`) | The extension's scripts in a real browser engine |

Three kinds of test are opt-in because they do real things:

```shell
# Runs the extension's scripts in headless Chrome, with a throwaway profile.
AUTOPILOT_LIVE_CHROME_TEST="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" \
  ./gradlew :shared:jvmTest --tests '*LiveChromeExtensionTest*' --rerun

# Sends real clicks and a key press to its own window. Keep your hands off the mouse.
AUTOPILOT_LIVE_INPUT_TEST=1 ./gradlew :autopilot:automation:jvmTest --tests '*LiveInputTest*' --rerun
```

**Practice assessment** (`LiveAssessmentPracticeTest`, opt-in): the rehearsal for "Answer and monitor remotely". A page
that imitates an SMY assessment runs in headless Chrome with the real extension scripts, the real runner, the real
computer and phone clients and a real AMC on this computer. It cuts and freezes each client's connection, restarts AMC,
and has a person answer in Chrome first; every question must be answered exactly once, with the phone's choice, and
submitted once.

- It needs an AMC started on this computer with a throwaway database and account, two approved machines of that account
  (one computer, one phone) and their access tokens. Never use the live AMC or a real account.
- `AUTOPILOT_PRACTICE_AMC_PORT`, `AUTOPILOT_PRACTICE_COMPUTER_TOKEN`, `AUTOPILOT_PRACTICE_PHONE_TOKEN`, and
  `AUTOPILOT_PRACTICE_RESTART` (a script that restarts that AMC; without it the restart step is skipped), beside
  `AUTOPILOT_LIVE_CHROME_TEST`. It takes about three minutes:
  `./gradlew :shared:jvmTest --tests '*LiveAssessmentPracticeTest*' --rerun`.

**What the automated tests can't prove:**

- Branded Chrome won't load an extension from the command line, so the live test uses stand-ins for the `chrome.*` APIs and fake video playback.
- Real autoplay rules, real sound, real players, and the extension loaded through `chrome://extensions` all need a person to try.
- Windows is exercised on Legion (install, launch, Smart App Control), but clicking in real Windows apps needs a person at the desktop.

### Windows 10

Windows 10 hasn't run AutoPilot yet; a static audit (28 November 2026) found nothing that needs Windows 11. Treat it as
expected to work until a real Windows 10 PC confirms it.

- **Runtime:** the MSI bundles the Microsoft Build of OpenJDK 25 (x64), with its own Visual C++ and Universal C runtime
    DLLs in `runtime\bin`, so nothing else needs installing. Windows 10 22H2 x64 is the target; ARM64 and 32-bit Windows
    aren't built.
- **Drawing:** Skiko uses Direct3D 12 on Windows and falls back to OpenGL, then software, when the graphics driver
    can't. To force one, set `SKIKO_RENDER_API=OPENGL` (or `SOFTWARE`) before starting the app.
- **Window frame:** dark mode uses DWM attribute 20, then 19 (Windows 10 before 20H1); the caption and text colours are
    Windows 11 only and Windows 10 ignores them. Snap Layouts on the maximize button are Windows 11 only; on Windows 10
    the button still maximizes and restores. The custom caption needs Windows 10 1607 or later (`GetDpiForWindow`).
- **Input, hot keys, display wake, secure storage, machine ID:** `SendInput` through AWT `Robot`, `GetAsyncKeyState`,
    `SetThreadExecutionState`, DPAPI and the registry `MachineGuid` all exist on Windows 10 unchanged.
- **Installer:** the same per-machine MSI (it asks for administrator approval) and upgrade code. Smart App Control
    doesn't exist on Windows 10; SmartScreen may still warn because the MSI isn't code-signed (**More info → Run
    anyway**).
- **Chrome:** Google still ships Chrome for Windows 10 and the extension loads the same way (Developer mode → **Load
    unpacked**). Google hasn't published an end date for consumers; enterprise support under Windows 10 ESU runs to
    October 2028.

---

## 18. Limits and troubleshooting

### Limits

- **Clicks go to a screen position.** Moving or resizing the Chrome window, or a layout shift, means a saved spot hits something else.
- **The spot isn't checked against the window.** The run checks that Chrome is in front, but a spot outside Chrome's window, or under another window, still gets clicked.
- **Chrome only.** `bringToFront` names Google Chrome, and other browsers aren't supported.
- **Pages with always-changing content,** like a clock, always look changed, so only the round limit stops the run.
- **Slow pages:** over 15 seconds to change after a click stops the run.
- **Videos:** canvas players and others without a standard `<video>` can't be seen, and a stalled video holds the run until you stop it.
- **One saved spot:** the same point is used every round.
- **Administrator apps on Windows** can't be clicked.

### Troubleshooting

| You see | Likely cause | Fix |
| --- | --- | --- |
| "Waiting for Chrome" | Chrome is closed, or the extension isn't added or is off | Open Chrome and check `chrome://extensions` |
| "Can't reach Chrome", port in use | Another copy of the app is running | Quit it and reopen |
| "Allow access" won't go away | The old permission belongs to an earlier build | Remove AutoPilot from the Accessibility list, add it again, reopen the app |
| Clicks do nothing | Same as above | Same as above |
| "Reading the page" stays | The tab wasn't refreshed after a reload, or the page can't run extensions (such as `chrome://` pages or the Chrome Web Store) | Refresh, or use another page (Sagar Mein Yog tabs reattach by themselves) |
| A Sagar Mein Yog run reloads its tab | Nothing changed for 5 minutes during module navigation or a chapter quiz (never in an assessment) | Nothing; it continues from the page shown. If it stalls again, the five-minute alert follows: check the run log's `recovery.*` events |
| "Chrome blocked sound" | Chrome's autoplay rule for this site | Click once on the course page in Chrome |
| "Bring Chrome to the front" | Another app, including AutoPilot, is in front | Click Chrome and leave it there |
| "Press play on the video in Chrome" | Chrome blocked autoplay, or the video was paused | Press play once |
| Scrolls past a video | The player has no standard video, or its button wasn't recognised | Turn the speed down, or press play yourself |
| Scrolling, but nothing moves | It chose the wrong scrollable area | Please report the page |
| Stops soon after a click | The click missed, or the page took over 15 seconds | Pick the spot again |
| Run ends as soon as you touch the mouse | The pointer-moved stop | Keep your hands off, or turn it off in Settings |
| F-keys don't work on a Mac | They're acting as media keys | Hold fn, or change the setting in macOS |
| Windows: "Smart App Control blocked an app" | An older build, or `AutoPilot.exe` opened directly | Install a current build and open AutoPilot from its shortcut ([installer fixes](../common/08_FIX_WINDOWS_INSTALLER.md)) |
| A course run pauses on a question | The answer bank has no exact match | Answer it in Chrome and approve; the correction is saved to the bank |
| Settings shows two extension versions | Chrome is still running the old extension | Reload it in `chrome://extensions` and refresh the course tab |

---

## 19. Timings and limits reference

| Value | Amount | Where |
| --- | --- | --- |
| Hot-key polling | 30 ms | `PollingHotKeyMonitor` |
| Front-app cache | 250 ms | `CachedForegroundApps` |
| Click: settle, hold, between clicks | 5, 5, 30 ms | `AwtPointerDevice` |
| Routine safety check | 50 ms | `ClickRun` |
| Routine re-check while waiting | 200 ms | `ClickRun` |
| Interval | 10 ms to 24 hours | `RoutineDraft` |
| Random extra wait | Up to 1 hour | `RoutineDraft` |
| Start delay | 0 to 60 seconds, default 3 | `RoutineDraft` |
| Limit | Up to 1,000,000,000 clicks or 7 days | `RoutineDraft` |
| Long poll hold | 20 seconds | `JvmLocalBridge` |
| Connected grace period | 5 seconds | `JvmLocalBridge` |
| Maximum event size | 16 KB | `JvmLocalBridge` |
| Content tick, on and off | 700 ms, 2 seconds | `content.js` |
| Frame record lifetime | 3 seconds | `background.js` |
| Service worker keep-alive | 20 seconds, plus a 1-minute alarm | `background.js` |
| Poll and event deadlines | 30 and 10 seconds | `background.js` |
| Course tab wake-up, script re-injection | 1 second, at most every 10 seconds | `course-automation-background.js` |
| Page-script message deadline | 30 seconds | `course-automation.js` |
| Sagar Mein Yog action reply | 15 seconds | `CourseAutomationSession` |
| Frozen-video restart | after 20 seconds still, at most once a minute | `CourseAutomationSession` |
| Stall before a reload; reload deadline; reloads per run | 10 minutes (module navigation only); 60 seconds; 5 | `CourseStallRecovery` |
| Stall alert | 5 minutes, repeating | `RoutineInactivityMonitor` |
| App message queue | 20,000 messages | `PageController` |
| Bottom tolerance | 2 pixels | `content.js` |
| No movement counted as the bottom | 3 seconds | `content.js` |
| Longest wait for a page to finish loading | 15 seconds | `content.js` |
| Video counted as on screen | 25% visible | `content.js` |
| Video end tolerance | 0.5 seconds | `content.js` |
| Wait after pressing a play button | 8 seconds | `content.js` |
| Scroll speed | 10 to 400 pixels a second, default 60 | `ClickRoutine.kt` |
| Rounds | 1 to 9,999, default 20 | `ClickRoutine.kt` |
| Scroll and click check | 50 ms | `ScrollClickRun` |
| Hold at the bottom | 2 seconds | `ScrollClickRun` |
| Page change timeout | 15 seconds | `ScrollClickRun` |
| History kept | 200 runs | `PreferencesRunHistoryStore` |
| Link port | 47613 | `BrowserExtension.kt` |

## Assessment modes and learning order

Sagar Mein Yog stores assessment mode, learning order and **Submit automatically** separately. With **Videos first**, Review approvals waits for a single confirmation after all available videos are complete before beginning the assessment pass; Automatic begins it by itself (owner request, 4 December 2026). Select **Assessment after each module** to handle assessments as each module's videos finish.

- **Automatic:** starts and answers saved exact matches. A saved unsubmitted status does not by itself add a start approval. Unknown answers pause for help. A failed assessment still requires an explicit retry choice.
- **Review approvals:** saved answers are available, but starts require approval.
- **Manual:** approved starts work without an answer-bank match; the user supplies answers and approves submission.
- **Submit automatically** (`CourseAutomationRoutine.autoSubmit`; owner request, 4 December 2026): Review and Automatic submit without asking once every answer of the attempt was seen selected, including answers from a phone or picked in Chrome (owner request, 5 December 2026: you already answered them; it used to ask whenever `outsideBank` held the module). With the setting off, the approval says when some answers didn't come from the bank. A routine saved before the setting (`autoSubmit` null) keeps what its mode did: Automatic submitted, Review asked.
- **An answer picked in Chrome** is saved at once (`PageController.autoSavedManualAnswer`) and queued for AMC; the Save prompt stays only when saving fails. Either button then closes it and the run clicks on by itself:
    - **Save and continue** replaces the bank's other answer, which the prompt shows, with yours; it is then uploaded like any confirmed answer, so a disagreement with AMC goes to its reviewers. If it still can't be saved (several answers in the bank, or a file that can't be written), yours is used for this assessment only, and the quiz log's red line says why (the bank's different answer, a bank that needs review, or a file that can't be written).
    - **Continue without saving** uses it for this assessment only.
    - **Clicking Next in Chrome yourself** also closes the prompt. The answer was seen selected, so it still counts towards submission.

### Answers from AMC first

Owner request, 4 December 2026: AMC is the source of truth for answers.

- **Before every routine** `PageController.syncAnswersFirst` calls `AmcSync.syncBeforeRun` (at most 30 seconds). Sagar Mein Yog answers no quiz or assessment until it ends (`answersChecking`); offline or failed, the run carries on with the local files.
- **While a browser routine runs** the answers sync every 2 minutes (`AppServices`), and every download is announced on `AnswerBankChanges.downloadedFromAmc`, so running routines read their bank again at once.
- **AMC wins** (`SqliteQuestionAnswerStore.applyOne`): AMC's answer replaces the local one, except an answer confirmed here and not yet uploaded, which stays until it has reached AMC's review.

### Approvals and answer counts on the phone

Contract [09](../shared/09_LIVE_ASSESSMENT_API.md#approvals-and-answer-counts). `PageController.liveApproval` turns the open decision (profile choice, retry, save answer, begin assessments, start, submit, certificate) into the run's `approval`; `approveFromPhone` acts on a phone's `approve` command only while that same decision is open, through the same functions as the computer's buttons, and answers `done` or `refused`. `answerCounts` sends the open assessment's answers by source (`CourseAutomationSession.assessmentCount`) and what the run learned, by quiz or assessment (`learnedCounts`). The phone's Live screen shows one card per run with these; the desktop running screen shows them under **Answers**.

### Answer and monitor remotely

With this routine setting (off by default; Review and Automatic modes only), the contract
[09](../shared/09_LIVE_ASSESSMENT_API.md) applies. `AmcLiveAssessment` (`feature:home` `domain/amc/LiveAssessment.kt`)
connects when a module assessment is first on the page and stays connected until the run ends.

- **Before starting or retrying** an assessment, the run waits while `remoteBlocked` says why: AMC must be connected and
  a phone must have answered a check within 15 seconds. An attempt already open on the page is not held back, as the
  site may be timing it.
- **An unknown question** goes to the phones at once, and the local alert plays. `PageController.useRemoteAnswer` saves a
  phone's answer as one confirmed here (so it goes to AMC for review) and `acceptRemoteAnswer` selects it on the page,
  only for that question with that option while nothing was chosen in Chrome.
- **Answers already known** are shown on the phones with where they came from.
- Everything sent is queued and repeated until AMC has it, so a lost connection delays but never loses a question. It
  can't pause a timer the site may run.
- Practice quizzes are never sent.

No assessment is started merely by opening AutoPilot. Run the saved routine to apply its options.

## Picture tests

**Overview:** a picture test draws a screen with made-up data and compares it with a saved picture. If a change alters a
screen it did not mean to alter, the test fails and shows the difference. Run `./dev shots` before and after a UI change;
use `./dev shots --record` only after a change you wanted, and look at the new pictures before committing.

**Technical:** `HomePicturesTest`, `ActivityPicturesTest` and `SettingsPicturesTest` (in each feature's `jvmTest`) use
`com.amc.testing.ui.SavedPictures` from `core:testing-ui`. Each scene is drawn at 412×915, 800×1280 and 1440×900 pixels
(density 1) in light and dark colours; pictures are in `feature/<name>/src/jvmTest/resources/pictures` and differences
are written to `feature/<name>/build/picture-diffs`. `AUTOPILOT_SHOTS_RECORD=1` records instead of comparing. The
pictures are recorded on macOS; a changed share of pixels above 0.2 % (tolerance 24 per colour channel) fails.
