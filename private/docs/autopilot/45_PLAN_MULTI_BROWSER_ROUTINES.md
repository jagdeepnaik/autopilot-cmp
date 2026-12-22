# Plan: notifications, phone refresh and routines in several browsers

**Type:** explanation · **Layer:** autopilot · **Checked:** 2026-12-22

## Overview

This page is a plan for running Sagar Mein Yog routines in several Chrome browsers at the same time, with notifications and phone refresh. It lists what the owner asked for, why it could not work before, and the design and phases. Its status is built, and only the live trial needs the owner's browsers.

## Technical

Status: **built** (owner approved every phase, 4 December 2026). Phase 7, the live trial, needs the owner's browsers.
Checkpoint before any of this work: commit `538fe2c`, local tag `before-multi-browser`.

## What the owner asked for

- One AutoPilot app runs Sagar Mein Yog in several Chrome browsers at the same time, each signed in as a different
  user.
- The working routine must not break: with one browser everything behaves exactly as today.
- At assessment time that browser's course tab comes to the front.
- When several browsers wait for an assessment, only one goes at a time. It finishes its assessment and saves every
  certificate; only then does the next browser get its turn.
- A clear way to start several routines.
- Decisions on 4 December 2026:
    - A run waiting for the turn carries on with other modules' videos and quizzes. It holds still only when it
      has nothing left to do except assessments.
    - The other browser routines (DGS, OLP, MarineSamraj) can run in parallel too. The routines that click with
      the mouse can't.
    - Phones are told live when an assessment answer isn't in the bank, and can answer it so the routine carries on.
    - A phone can ask the computer to refresh a stopped run's page from the user card. The computer refuses during
      an assessment.

## Words used here

- **Browser:** one Chrome profile (or one Chrome started with its own `--user-data-dir`) with AutoPilot Page Helper
  loaded. Each has its own copy of the extension, its own cookies and so its own course user.
- **Run:** one browser routine (Sagar Mein Yog, DGS, OLP or MarineSamraj) running in one browser.
- **Assessment turn:** permission, held by one run at a time, to bring its tab to the front and answer an assessment.

## Why it can't work today

Found by reading the code (4 December 2026):

1. **The link has no idea which browser is talking.** The app publishes one command on port 47613
   (`LocalBridge.jvm.kt`); every browser polls it and gets the same command with the same session. Events carry no
   browser ID, and `connected` is one yes/no for all of them. The extension stores no ID of its own, and the fixed
   manifest `key` gives every profile the same extension ID.
2. **The app holds one run.** `PageController` keeps a single `activity`, `courseAutomation`, `courseProgress`,
   snapshot assembler, stall recovery, front notice, quiz log and live-assessment run. `ClickController.start()` and
   `PageController.start()` refuse a second routine. The view model and screens read one `page.activity`.
3. **Shared side effects.**
    - Every profile downloads certificates into the same `~/Downloads`. The certificate store takes the newest PDF
      since the click, so two runs downloading together could take each other's file.
    - The run log keeps one open run, and starting a second closes the first as Interrupted.
    - Live assessment for the phones holds one run.
    - The answer bank is safe: SQLite writes are serialised in one process.
    - Progress is already kept per SMY profile.
4. **Both browsers would grab focus.** The 5-second notice and `bringSmyToFront` are decided inside each extension, so
   two assessments would fight for the screen.

## Design in one picture

```text
Chrome profile A (Page Helper, browserId A) ─┐                  ┌─ Run A (SMY, user Ravi) ──┐
Chrome profile B (Page Helper, browserId B) ─┼── port 47613 ────┼─ Run B (SMY, user Asha) ──┼─ Assessment turn
Chrome profile C (Page Helper, browserId C) ─┘  per-browser     └─ Run C (SMY, user Neel) ──┘  (one holder, queue)
                                                commands/events
```

## Rules that keep today's routine safe

- **One browser, same behaviour.** With one browser connected, the commands, the screens and the timing stay the same
  as now. The existing SMY tests must pass unchanged after every phase.
- **An old extension still works.** A Page Helper without an ID is treated as the single "default" browser, exactly as
  today; only one run is possible with it.
- **Browser routines run in parallel; mouse routines don't** (owner decision, 4 December 2026).
    - Sagar Mein Yog, DGS, OLP and MarineSamraj can each run in their own browser at the same time, mixed in any
      combination: one run per browser.
    - The routines that click with the real mouse or keyboard stay one at a time and can't start while any other
      routine runs. That covers the click routines, plus scroll and click, whose picked-spot clicks need the real
      mouse and the screen.
    - DGS, OLP and MarineSamraj leave their assessments to you, so only Sagar Mein Yog takes the assessment turn.
- **One run per SMY user.** A second run that finds the same SMY profile as a running one stops at once and says which
  browser already has it.
- **Each phase ships on its own**, with a tag before it, so any phase can be rolled back.

## Phase 1: notifications that actually reach you (AutoPilot only, works with today's single run)

Checked on 4 December 2026 by reading AutoPilot and AMC.

What works:
- **Desktop sounds.** The desktop plays a sound for an unknown answer, repeated every 30 seconds. It also plays one
  for a failed assessment, and for a run stalled 5 minutes (after one automatic reload).
- **Phone questions (remote assist).** With remote assist on, phones get a loud, ringing notification for a question
  the bank doesn't have, and can answer it so the run carries on. AMC's live stream already works this way.
- **Phone progress notices** for: assessment passed, certificate saved, all modules finished.

What's missing, and the fix:

| Gap | Fix |
| --- | --- |
| The desktop never shows a system notification, only a sound and text in its own window. The tray notifier exists but nothing calls it | Show a desktop notification (macOS Notification Centre, Windows toast, Linux tray) for an unknown answer, a failed assessment, a stall, and any approval or certificate to confirm. Each names the browser and SMY user. Clicking it opens the Running routine screen |
| Approvals (start or submit an assessment, confirm a certificate) make no sound | Play the question sound for them too |
| Remote assist is off by default, per routine | Keep it off, but when it's off and an answer is unknown, the desktop notification says "Turn on Ask my phone" |
| If the phone drops during an assessment, nothing notices | Re-check readiness every 15 seconds during the assessment as the contract says, and show "No phone is answering" as an alert. The local sound and desktop notification keep going |
| A question with fewer than 2 or more than 20 options, or repeated options, can't be sent to phones | Keep it on the computer, and the phone shows "a question needs answering on the computer" |
| Phones aren't told about a stall, a failed assessment or an approval | Phase 2 (run status) |
| Phones hear nothing while AutoPilot is closed (Android background listening is optional and off; the iPhone has none) | Not now (owner decision, 4 December 2026): no push service. While AutoPilot is open on the phone, Android and iPhone must both ring, notify and let you answer the same way. That's checked on both in the Phase 7 trial |

Tests: which events raise which notification and sound; nothing is raised for a single run's ordinary steps.

## Phase 2: phones see every run and can refresh a stopped page (AMC + AutoPilot, contract change)

**Socket.IO isn't needed.** AMC already keeps a live connection to every computer and phone (`GET /live/stream`,
server-sent events, a beat every 15 seconds). Commands go the other way as ordinary requests. Adding Socket.IO would
add a library on both sides and nothing new. This phase widens the existing live API instead.

Contract (`docs/shared/09_LIVE_ASSESSMENT_API.md` in the hub; AMC owns it; additive, so MINOR for AMC):

- **Runs.** While any routine runs, the computer sends its status with `PUT /live/runs/:clientId`:
    - fields: `profileName`, browser name, routine kind, `module`, `phase` and a short `detail`;
    - `phase` is one of `learning`, `waitingForTurn`, `assessment`, `needsYou`, `stalled`, `failed` or `finished`;
    - it's sent on change and at least every 60 seconds, and `DELETE` at the end.
- **What phones get.**
    - The phone `snapshot` gains `runs`, and a new `run` event reports each change.
    - A `needsYou`, `stalled` or `failed` phase raises a phone notification. That closes the Phase 1 gap.
- **Several live sessions per computer.**
    - `POST /live/sessions` takes an optional `runKey` (the browser's ID).
    - AMC then ends only the older open session with the same `runKey`, instead of every open session of that
      computer (today's rule in `liveService.ts`).
    - Without `runKey`, today's rule stays, so older AutoPilot builds keep working.
- **Refresh from the phone.**
    1. The phone sends `POST /live/runs/:id/refresh`.
    2. AMC sends the computer a `command` event: `{ id, kind: "refresh", runId }`.
    3. The computer replies with `POST /live/commands/:id/result`: `{ outcome: "done" | "refused", reason }`.
    4. AMC passes the result to the phones as a `command` event.
    - A command not answered within 30 seconds is reported as `expired`.

Computer side (AutoPilot):
- **What a refresh does.** It reloads only that run's course tab, using the same reload the automatic recovery uses.
  The run then carries on from what the page shows.
- **When it's refused** (owner decision, 4 December 2026): never while the run is in assessment mode. That covers:
    - an assessment page open;
    - holding the assessment turn;
    - an assessment question waiting for an answer;
    - a submit or retry in progress;
    - a certificate download running.

  The reason is sent back, for example "In an assessment; not refreshed".
- **Timing.** At most one refresh per minute per run. The automatic refresh stays as it is: one reload per stall,
  never during an assessment.
- Every refresh, and who asked, goes into the run log.

Phone side (AutoPilot phone app, Android and iPhone):
- Each user card shows that user's run, if there is one: computer, browser, module, status, and how long since it
  last moved.
- **Refresh page** is enabled only when the computer would accept it. Otherwise the button shows why ("In an
  assessment"). After pressing, the card shows "Refreshing…", then the result.
- The Live screen lists every open assessment (one per browser), each with its turn status.

AMC side:
- Routes, validation, storage (runs kept only while open, plus 1 hour), serializer and tests.
- The admin page for live sessions also lists runs (standing rule: the admin manages every connected app from AMC).

## Phase 3: give every browser an identity (link only, no new behaviour)

- Extension (1.19.0):
    - On first start, Page Helper creates a random `browserId` and keeps it in `chrome.storage.local` (adds the
      `storage` permission).
    - It sends the ID on every poll (`GET /state?after=N&browser=…`) and in every event.
- App bridge:
    - Keeps a list of connected browsers (ID, last poll, extension version, and the SMY user its course page last
      showed).
    - Can publish a separate command per browser; a browser without its own command gets the shared one, as today.
    - Events reach the app with the sender's ID.
- Help and Settings show **Browsers**: each connected browser as "Browser 1 · Ravi Kumar" (the SMY name once seen).
  The owner can rename one ("Office laptop – Ravi").
- Tests: the bridge routes commands and events by ID; an old extension without an ID still works.

## Phase 4: one run per browser (still one run at a time)

Changed during the work (4 December 2026): rather than moving the run's state out of `PageController`, **each browser's
run gets a `PageController` of its own**. That leaves the routines' code exactly as it is, which is the safest way to
keep today's single run working.

- `ScopedBridge` is one run's view of the link.
    - **Unbound**, it is the link itself, exactly as with one browser. It hears every browser except those another
      run has.
    - **Bound to a browser** (`bind`), it publishes only to that browser, hears only that browser's events, and is
      connected only while that browser checks in. The shared state then says `{"enabled":false}`, so a browser
      without a run stays idle.
    - `BrowserClaims` makes sure a browser belongs to one run at most.
- The first run's controller uses an unbound `ScopedBridge`, so nothing changes until a run is started in a chosen
  browser (Phase 6).
- `AmcLiveAssessment` sends the browser as `runKey`, so AMC keeps one live assessment per browser.
- `PageController.browserLabel` names the browser in notifications and in the status the phones see.
- Run logs: `RunLogServices.newLog` gives each further run its own writer in the same folder, and no log still being
  written is uploaded.

## Phase 5: the assessment turn

A new `AssessmentTurn` coordinator in the app:

1. **Asking for the turn.**
    - A run asks as soon as it wants an assessment step: start, answer, next, submit, confirm or retry, or the review
      mode's approval to start.
    - Requests queue first come, first served.
2. **Holding it.**
    - Only the holder's command allows front-needing actions (`assessmentTurn: true`). The extension then shows its
      5-second notice and brings that profile's window and tab to the front, as today.
    - The app also brings Chrome to the front.
    - Every other browser's command says `assessmentTurn: false`. Its extension never shows the notice or takes focus,
      and that run shows "Waiting for the assessment turn (Browser 2 is answering, you are next)".
3. **Keeping it until certificates are saved.** The holder keeps the turn until all of these are true:
    - no assessment is open or waiting;
    - every passed module has its certificate saved (`hasCertificate`);
    - no certificate download is pending.

   Doing certificates inside the turn also fixes the shared `~/Downloads` problem: only one browser downloads at a
   time.
4. **When the holder needs you** (unknown answer, failed attempt to retry, certificate to confirm), it keeps the turn
   and the alert sounds, so the screen never jumps to another browser while you are answering.
5. **Handing over.**
    - The turn passes to the next run in the queue when the holder finishes those steps, stops, ends or loses its
      browser for 60 seconds.
    - The next holder then gets its own 5-second notice.
6. **Other front grabs.** A video that won't play in the background may come forward briefly only when no assessment
   turn is held. Otherwise it waits.
7. **What waiting runs do** (owner decision, 4 December 2026): they don't hold still.
    - A run waiting for the turn carries on with other modules' videos and practice quizzes. It comes back to the
      assessment once it gets the turn.
    - It holds only when nothing is left except assessments, and then it stays in the queue.
    - This needs `CourseAutomationSession` to skip a module whose assessment is waiting for the turn. The skip happens
      only while the turn is held elsewhere, so a single browser behaves as today.
    - With "All videos first", the run simply finishes the videos first, as today.
8. **Practice quizzes in parallel.** Today a practice quiz also brings the tab to the front, because it uses the
   same answer steps. In parallel mode practice quizzes are ungraded, so they are answered in the background without
   the 5-second notice. Graded assessments still come to the front, and only for the turn holder. If a live test
   shows the site ignores background quiz clicks, practice quizzes get a short front slot instead, only while no
   assessment turn is held.
9. **Phones (live assessment):** see Phase 2. Each run has its own live session. The phone marks the one that holds
   the turn, and shows the others' queue position.

Tests:
- a queue of three runs;
- the turn is held through a manual answer and through certificate downloads;
- release on stop, end or disconnect;
- a non-holder never sends a front request;
- a single run gets the turn at once, exactly as today.

## Phase 6: starting and watching several routines

**Starting** (recommended):
- When you press Start on a Sagar Mein Yog routine and more than one browser is connected and free, a dialog lists
  the browsers. Each row shows its name, the SMY user seen and whether it is free. Choices:
    - **Start in this browser** (one);
    - **Start in all free browsers** (several);
    - with one browser, it starts at once, as today.
- Every run uses that routine's settings. Each run picks and confirms its own SMY profile, as today.
- A browser that's already running is shown but can't be chosen.
- Alternative considered: a separate saved routine per browser. Rejected because it duplicates routines and settings.

**Running routine screen:**
- At the top, a **Runs** list: one row per run with browser, SMY user, current module, status and a turn badge
  ("Assessment turn" or "Waiting, 2nd in line").
- Selecting a row shows today's detail panel for that run (status, current activity, quiz and assessment log, module
  progress); the panel itself is unchanged.
- Each row has **Stop**, and there is a **Stop all**. The hot key and floating Stop button stop all.
- A run needing you is marked and moves to the top. Its alert names the browser.

**Help:** how to make a Chrome profile per user and load Page Helper in each.

## Phase 7: trial

- Unit and bridge tests from each phase, plus a fake two-browser test of the whole flow.
- Live on the Mac with two Chrome profiles and two SMY users:
    - videos run in both in the background;
    - the assessments queue;
    - each certificate lands in its own profile folder;
    - AMC shows both users' progress.
- Then on the Legion.
- Docs: this file becomes the design section in `30_HOW_AUTOPILOT_WORKS.md` and `40_CHROME_EXTENSION_ARCHITECTURE.md`;
  CHANGELOG entries. Phase 2 has the only AMC contract change; progress is already per SMY user.

## Order and size

- Phases 1 and 2 help today's single run, so they come first.
- Phases 3 to 7 are the multi-browser work. Each phase is shipped, installed and tried before the next one starts.

| Phase | Projects | Size |
| --- | --- | --- |
| 1 Notifications | AutoPilot | small |
| 2 Run status and phone refresh | Hub contract, AMC, AutoPilot desktop and phone | medium |
| 3 Browser identity | AutoPilot (extension and bridge) | small |
| 4 Run objects | AutoPilot | large, riskiest |
| 5 Assessment turn and parallel routines | AutoPilot | medium |
| 6 Starting and watching several runs | AutoPilot | medium |
| 7 Trial | Mac, then Legion | small |

## Decided (4 December 2026)

- Chrome **profiles** in one Chrome, one SMY user per profile. Separate Chrome copies aren't supported.
- At most **5 runs** at once.
- Assessment turn order: first come, first served.
- A run waiting for the turn carries on with other modules' videos and quizzes; it holds only when nothing but
  assessments is left.
- DGS, OLP and MarineSamraj also run in parallel; the mouse and keyboard routines, including scroll and click, don't.
- Live notification and phone answering for unknown answers (Phase 1 and the existing live API); phone refresh from
  the user card, refused during an assessment (Phase 2).
- No Socket.IO: the existing live stream does the job.
- No Apple push now. Phones are told while AutoPilot is open on them, Android and iPhone alike.
- The **Windows computer** (desktop app) runs the routines. The **Android and iPhone** apps are remote monitors: they
  watch, answer questions and ask for a refresh.
