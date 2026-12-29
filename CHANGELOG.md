# Changelog

Every app change adds a line under `## [Unreleased]`. `./dev version patch|minor|major` turns that section into the
release's `## [x.y.z]` section, and `./dev publish` uses it as the release notes on AMC downloads.

## [Unreleased]

## [1.24.2] - 2026-12-29

- Quiz log: when an answer you picked in Chrome can't be saved, the red line now says why (the bank has a
  different answer, the bank needs review, or the file can't be written) instead of only "Couldn't save your answer".
- Windows: `./dev check` now fails if the installer's upgrade code is another app's (no change to the app). SeaQ
  Studio 1.0.0 to 1.0.11 used AutoPilot's code, so installing either app on Windows removed the other; Studio 1.0.12
  has its own code (29 December 2026).
- Windows build fixed (no change to the app): the Legion build ran tests in `:core:automation`, renamed
  `:autopilot:automation` on 22 December, and compiled a leftover generated file from the old package name; the
  generated config folders are now emptied before each write.

## [1.24.1] - 2026-12-24

### Fixed

- **A run no longer sticks on "Save this answer to the question bank?":** when the bank held a different answer,
  **Save and continue** repeated the same refused save and nothing happened. The prompt now shows the bank's answer,
  **Save and continue** replaces it with yours, and if it still can't be saved your answer is used for that assessment
  and the run goes on. Clicking **Next** in Chrome yourself no longer leaves that answer uncounted at submission.

### Other

- **Code formatting (no change to the app):** all code is formatted with ktlint; `./dev format` rewrites it and
  `./dev check` refuses unformatted code (decision C12).
- **Tablets and opened foldables (Android):** the navigation is a rail at the side instead of the bottom bar, the top
  bar is taller and shrinks as you scroll, and pages no longer swipe there. A phone turned sideways gets the same.
  Phones held upright and computers are unchanged (decision C10).
- **Code rules (no change to the app):** `./dev check` and `./dev security code` run detekt; the 1,028 findings that
  existed are in `detekt-baseline.xml`, which only shrinks (decision C08).
- **Library check (no change to the app):** what ships is listed in `gradle.lockfile` files and
  `./dev security code` checks it with OSV-Scanner; no advisory on 23 December 2026 (decision C09).
- **Logger names written out (no change to the app):** `core:logger` builds in explicit API mode (decision C11).

## [1.24.0] - 2026-12-22

- **MarineSamraj is removed (owner decision, 22 December 2026):** the MarineSamraj public Q&A routine, its page in the
  editor and the run screen, its Chrome extension scripts (the extension is now 1.20.0: reload it in every browser) and
  its bank are gone from the app. A MarineSamraj routine saved by an older version is skipped when routines load and the
  others load as before; its Q&A file, progress records and run logs stay on the computer, unused. Q&A sync now covers
  three banks (Sagar Mein Yog, OLP, Seagull).
- **Structure and security checks (no change to the app):** `./dev check` also checks the feature packages, the layout
  class, the Room schema hashes and the Android component names; `./dev security code` runs gitleaks and Semgrep
  (decision C07).
- **Navigation, app definition and screen kinds (no change to the app):** AutoPilot's top-level routes move from
  `core:ui` to `autopilot/navigation`; `core:shell` holds the `AppDefinition` and `shared` declares AutoPilot's;
  `core:ui` gains `LayoutClass` (phone, tablet, desktop), provided to every screen. The unused `RouteFlow.PairDevice`
  and `Send` routes are removed. Pictures are unchanged (decision C06).
- **The AMC client is its own module (no change to the app):** `AmcApi`, its wire models, `KtorAmcApi` and the update
  check result move from `feature:home` and `feature:shared` to `autopilot/network` (`com.amc.autopilot.network`);
  `Sha256` moves to `core:common`. Paths, headers and bodies are unchanged (`KtorAmcApiTest` moved with the client).
- **Picture tests (no change to the app):** `./dev shots` draws Home, Activity, Settings, Help and the AMC sync page at
  a phone, a tablet and a desktop size in light and dark colours (60 pictures) and compares them with the saved ones;
  `./dev shots --record` saves new ones after a wanted UI change. They were recorded before the UI-touching steps of
  the restructure, so later steps must leave them unchanged.
- **Documentation split by layer (no change to the app):** `private/docs/` now has `common/`, `foundation/`, `autopilot/`
  (was `project/`) and `decisions/`; every guide has a type line with its layer, an Overview and a Technical section;
  indexes are generated and `./dev check` checks the standard, links, indexes and a shrink-only word baseline.
  `AGENTS.md` has Parts A, B (platform layers) and C (AutoPilot).
- **Platform layout (no change to the app):** `platform.settings.gradle.kts` lists the reusable modules, `core/VERSION`
  and `CHANGELOG_PLATFORM.md` give the platform its own version (1.0.0), the module-layer check now covers core,
  `autopilot/*` and features, and `./dev check` runs it with the product-word check for `core/`.
- **AutoPilot's database is its own module (no change to the app):** the Room database, its learning-progress tables
  and the question-and-answer SQLite files move from `core/persistence` to `autopilot/database`
  (`com.amc.autopilot.database.room` and `.qa`). Table definitions, file names and both schema identity hashes are
  unchanged. `core/persistence` keeps only the reusable preference stores.
- **Product code leaves `core/` (no change to the app):** the mouse, keyboard and front-app code and the link to the
  Chrome extension are now the app's own layer, `autopilot/automation` and `autopilot/localbridge`
  (`com.amc.autopilot.automation`, `com.amc.autopilot.localbridge`). `core/` is meant to be reused by other apps.
- **Code packages renamed (no change to the app):** `com.jagdeep.*` is now `com.amc.*`, like the other apps on the shared
  platform. The Android application ID, the macOS bundle ID, the iOS identifiers, Keychain services, the desktop window
  preferences node, saved data and the Room schemas keep their values (identity hashes unchanged). The Android components
  named in the manifest (`MainActivity`, `MainApplication`, the accessibility service, the update receiver, the live
  monitor service and the progress job) keep their old `com.jagdeep.autopilot.*` class names, so the enabled
  accessibility service, scheduled jobs and shortcuts keep working; `./dev check` pins them.
- **Build (no change to the app):** the Gradle set-up every module repeated now lives in `build-logic/` as convention
  plugins (`amc.kmp-base`, `amc.kmp-library`, `amc.feature`, `amc.android-app`, `amc.desktop-app`); module build files
  keep only their own lines. Tests (995), the Android package identity and the desktop build are unchanged.
- **DGS says how to get unstuck:** when the open DGS page stops answering for 20 seconds (usually after Chrome or
  the extension restarted), the run now asks you to click a link inside the DGS page, such as E-BOOK, instead of
  only waiting. It never asks you to reload the tab.

## [1.23.7] - 2026-12-07

- **Monitoring notification you can close (phone):** "Monitoring assessments" now starts when you open Live, not as
  soon as the app opens. Its notification has a Close button; closing it (or swiping it away) stops monitoring, and
  it doesn't come back until AutoPilot is started again.

## [1.23.6] - 2026-12-05

- **Updates noticed while the app stays open:** AutoPilot now also checks for a newer version every 30 minutes, so
  the update icon appears without restarting the app or opening Settings.
## [1.23.5] - 2026-12-05

- **Account grouped like the rest of Settings (phone):** each account on the phone is a row (Signed in, or Switch),
  followed by Add account, what this phone shows, and Sign out, instead of separate cards and a loose button.
## [1.23.4] - 2026-12-05

- **Update in sight:** when a newer version is available, a download icon appears in the computer's sidebar above
  Help, and in Home's top bar on the phone. It shows how far the update is ("Downloading 42%", "Install 1.23.4"),
  and opens a window with the progress bar and Install.
## [1.23.3] - 2026-12-05

- **Simpler version in About:** Settings shows the version and build, for example 1.23.2 (305), on the computer and
  the phone. The commit is no longer shown.
## [1.23.2] - 2026-12-05

- **Cleaner empty Home:** with no routines, Home shows only the centred "No routines yet" with New routine, not a
  second "No routine yet" panel above it.
## [1.23.1] - 2026-12-05

- **Permissions only when a routine needs them:** the phone no longer asks to show notifications when the app opens.
  A routine that clicks in other apps asks for Accessibility access when you start it, and browser routines ask for
  nothing. Progress notifications have an Allow button in Settings.
- **No starter routine on a fresh install:** a first install starts with an empty routine list, and you create your
  own. Installing again or updating keeps every routine you saved.
## [1.23.0] - 2026-12-05

- **Updates install from inside the app:** when AMC has a newer version, AutoPilot downloads it in the background,
  checks it, and installs it with one tap in Settings → About, never while a routine runs or waits to start. On
  Windows, macOS and Linux the app closes, installs and opens again (Windows asks for an administrator's approval,
  Linux for your password). On Android, Android asks you to confirm; the first time, allow installs from AutoPilot.
  Switches in About turn off the automatic download, or install by themselves when nothing runs. Install this version
  the usual way once; later versions then update from inside the app.
- **One browser's assessments at a time, start to finish:** while one browser answers its round of assessments (its
  tab in front), the others don't begin theirs or ask to start one, on the computer or on your phone. They wait for
  the turn and show that they are waiting, then carry on when the round is done.
- **Who is signed in, before a later start:** when you press Start for a time later, AutoPilot reads who is signed in
  to Sagar Mein Yog in that browser at once, and shows the name in Starting later and on your phone while it waits.

## [1.22.2] - 2026-12-05

- **Submit automatically includes your answers:** with Submit automatically on, the assessment is submitted by itself
  once every answer is selected, even when you or your phone answered some of them.
- **Phone decisions arrive reliably:** the desktop app sends far fewer live updates, so AMC no longer stops listening
  partway through an assessment. The Approve submission pop-up and every other decision now reach the phone, and the
  phone hears when its decision was used.

## [1.22.1] - 2026-12-05

- **Latest answers before every assessment:** right before a graded assessment starts, AutoPilot syncs with AMC, so
  answers learned since the run began (on any computer or phone) are used. Offline, it uses the answers on this
  computer.
- **Phone Settings tab:** Settings replaces Account in the bottom bar. Your account is its first section, and a
  button in its top bar shows who is signed in and switches to another account on this phone.

## [1.22.0] - 2026-12-05

- **Where each answer came from:** AutoPilot now records whether a learned answer came from a chapter quiz, an
  assessment's review, your phone or the browser, and which quiz or assessment, and sends it to AMC with the answer so
  reviewers can see it.
- **Phone live cards keep one shape:** a card no longer grows and shrinks as the run moves. Refresh page sits beside
  the name, the computer shows in the card, and Learned opens a list grouped by where the answers came from.
- **Answer and decide from the phone, as on the desktop:** a question the bank can't answer, and every decision the
  desktop app asks for, show highlighted in the run's card and open as a pop-up.
- **Phone Live page:** Activity opens from an icon in the top bar; browser tabs are evenly spaced.

## [1.21.1] - 2026-12-04

- **Each browser on its own:** the running screen lists every browser you started, with the person signed in there,
  and keeps it whatever happens. Each has small Start or Stop, Start now and Update time links, and its own tab; none
  touches the others. The Start list ticks the browsers you used last time.
- **Home stays plain:** start times show only on the running screen. Stopping everything goes back to Home; a run
  that ends by itself shows its summary.
- **Phone Live tab:** Live replaces Activity in the bottom bar, with Live and Activity side by side inside. It no
  longer shows Offline by mistake.
- **Phone Live cards, redesigned:** one card per running routine with who, what it is doing now, the module, the
  assessment, what it needs from you and Refresh page. The Sagar Mein Yog person cards no longer repeat it.
- **Mac notices come from AutoPilot:** they show AutoPilot's name and icon instead of "Script Editor", and none pops
  up while AutoPilot is in front.

## [1.21.0] - 2026-12-04

- **Start each browser at its own time:** with several browsers, tick each one and type when it starts (now, 45,
  1:30 and so on). AutoPilot remembers the time for each browser and starts it once. A run started later confirms
  the signed-in Sagar Mein Yog profile by itself when it is a saved profile.
- **The running screen shows every browser:** Start always opens it. With more than one browser, each has its own
  tab, named after it; a start waiting for its time shows a countdown with Cancel.
- **Browsers are named after their Chrome or Edge profile** ("Your Chrome", "Test-1") and are remembered. A name you
  chose in Help stays, and every run log records it.
- **Two Chrome profiles no longer fight over one run:** each run follows only its own browser.
- **Clear when a routine doesn't start:** a red "Didn't start" notice stays on Home with the reason, and names the
  browser whose Page Helper needs a reload. An out-of-date browser that isn't used doesn't matter.
- **Phone:** starts set for later show with a countdown; runs are grouped by computer with a tab per browser and stay
  in a fixed order; the connection is a small badge in the top bar, and "Keep monitoring with the app closed" is in
  Settings → Notifications; a refresh or approval reaches the right browser.
- **OLP works again:** chapters open (they are pop-up windows, which Chrome blocked), it stays on its course instead of
  going back and forth to search, and it never opens the assessment. Chrome extension 1.19.3: reload it in every
  profile.
- **Tidier:** Settings drops the unused Routine files section and the Q&A folder row, and the Firefox extension has
  its own folder next to the Chrome one.

## [1.20.1] - 2026-12-04

- **Switching accounts on the phone no longer closes the app:** switching between a reviewer and an ordinary account
  crashed it.
- **Progress opens each routine on its own screen:** one card per routine (Sagar Mein Yog, DGS e-learning, OLP,
  MarineSamraj) with a short summary; tap it for its profiles or what runs now.
- **Clearer account switching:** each account is a row with its name, role and a Switch button.

## [1.20.0] - 2026-12-04

- **Signs in by itself after approval:** a new computer or phone waiting for the admin's approval keeps trying in the
  background and gets in as soon as the admin approves. No more Try again.
- **New phone tabs:** Home (was Routines), Progress, Review for reviewers, Activity and Account last. Settings is in the
  Account screen's top bar.
- **Activity shows what your routines do, live:** while the app is open and connected, each step, question, decision
  and refresh appears as it happens.
- **Progress groups by routine:** Sagar Mein Yog has its own card with its profiles, and each other routine running now
  has its own card.

## [1.19.0] - 2026-12-04

- **Answers come from AMC first:** every routine syncs its answers with AMC before it starts (at most half a minute;
  offline, it carries on with this computer's answers), every two minutes while a routine runs, and passes new answers
  to running routines at once. AMC's answer always replaces the local one once your correction has reached AMC.
- **Submit automatically:** a new Sagar Mein Yog setting. It submits an assessment only when every answer came from the
  saved answers; if you or your phone answered any question, it asks first. Routines saved before keep what they did.
- **Automatic mode no longer asks before the assessments** after "Videos first". A retry after a fail still asks.
- **An answer picked in the browser is saved by itself** and sent to AMC, with no Save prompt. It asks only if saving
  fails.
- **Approvals from your phone:** begin the assessments, start or submit one, retry, certificate downloaded, save an
  answer and which profile is signed in can all be decided on the phone or the computer; the first decision counts.
- **Where answers came from:** the phone and the running screen show the open assessment's answers (saved answers,
  phone, browser) and how many answers the run learned from each quiz or assessment.
- **New Live screen on the phone:** one card per routine with who, module, progress, what it needs and its answers.
  The desktop running screen groups the answers and the routine's settings.
- **Help rewritten in plain words:** first-time setup, how a run works, the routine settings, approvals and the phone.
- **Update the phone app too:** phone approvals and the new Live screen need this version on both the computer and the
  phone.

## [1.18.0] - 2026-12-04

- **After updating:** reload AutoPilot Page Helper (now 1.19.2) in every Chrome profile, from chrome://extensions. Help
  in the desktop app shows the version each browser has loaded.
- **AMC:** AutoPilot now works with AMC at `https://amc.naikio.in` instead of Cosmos. Everyone signs in again once, and
  the first sync downloads the approved answers again; answers you confirmed and have not sent yet are kept and sent.
- **Routines in several browsers at once:** Sagar Mein Yog, DGS, OLP and MarineSamraj can each run in their own Chrome
  profile at the same time, up to five; the mouse and keyboard routines still run alone. With Sagar Mein Yog, one
  browser at a time answers an assessment, with its tab in front, until its certificates are saved; the others queue,
  first come first served, and carry on with videos and chapter quizzes meanwhile.
- **Starting and watching several routines:** with more than one Chrome profile connected, Start asks where to run the
  routine: in one browser, or in all the free ones at once. While a routine runs, Home offers to start the selected
  routine in another free browser. The running screen lists every run (browser, course user, what it is doing, its place
  for the assessment turn) with Show and Stop for each, and Stop all. With one browser nothing changes.
- **Every Chrome profile is its own browser:** AutoPilot Page Helper 1.19.0 gives each Chrome profile its own id, so
  AutoPilot can tell them apart. Help lists them under **Browsers** ("Browser 1", "Browser 2"…), connected or not, with
  the course user each showed; rename one to know it at a glance. Reload Page Helper in every profile.
- **Help has a tutorial for several routines at once:** setting up a Chrome profile for each user, starting and watching
  routines, what can and can't run together, what happens by itself, the phone, and what to do if something's wrong.
- **Your phone sees every routine and can refresh a stopped page:** each user card in SMY progress shows that user's
  running routine (learning, in an assessment, needs you, stopped moving) with **Refresh page**, and the Live screen
  lists every routine. Refresh reloads only that course tab, never during an assessment. The phone notifies when a
  routine needs you, stops moving or fails, while AutoPilot is open on it.
- **Assessments answered from your phone:** a new Sagar Mein Yog option, "Answer and monitor remotely". When the bank
  has no answer, the question and its options go to your phone and your answer is selected on the computer. On Android,
  SMY progress → Live assessments shows every question as it happens and rings until a waiting one is answered; iPhone
  has the same screen while AutoPilot is open on it.
- **Desktop notifications when a routine needs you:** an unknown answer, an answer or approval to confirm, a failed
  assessment, a profile to choose, a certificate to save, or a routine that stopped moving shows a system notification
  naming the course user (on Windows, clicking it brings AutoPilot forward). Approvals now ring too. If no phone is
  answering a question sent to it, the status says so in red.
- **Phone notifications (Android and iPhone):** AutoPilot tells you when someone passes an assessment, a certificate is
  saved, or all ten modules are finished. Turn it on or off in Settings (Android) or Account (iPhone).
- **Videos start again after a refresh:** Chrome forgets your click on the course page when it reloads, and then won't
  start a video with sound, so after a refresh from the phone or a stall recovery the video stayed paused and AutoPilot
  kept trying. Page Helper 1.19.1 now plays it muted when Chrome refuses sound, which Chrome always allows, and the
  routine carries on. Reload Page Helper in every profile.
- **Stall recovery keeps trying:** a stopped Sagar Mein Yog page is no longer reloaded at most five times a run. Each
  stall gets a reload, and if one doesn't help, the next follows after another five minutes without progress. The stall
  alert still rings to tell you. Assessments are still never reloaded.
- **Every browser's routine is watched for stalls:** a routine in any browser that makes no progress for five minutes
  now shows its own warning, rings and sends a notification naming its browser, and the phones show it as stopped.
- **Answers are shared between browsers at once:** an answer one browser's routine saves (learned from a quiz, given on
  the phone, confirmed or reviewed by you) is used straight away by the routines in the other browsers, not only at
  their next start. Answers kept just for the current attempt stay as they are.
- **Sagar Mein Yog quizzes learn from wrong answers again:** after a wrong practice-quiz answer the course site now
  marks the right option with a plain "Correct" badge. AutoPilot reads it, saves the right answer to the answer bank and
  sends it to AMC. Reload AutoPilot Page Helper (version 1.18.1).
- **Quizzes and assessments section** on the running routine screen: each question, the answer chosen, the site's
  verdict (correct, or wrong with the right answer), what was learned and each assessment result, live as they happen.
  It's a fixed-height box that scrolls inside, newest at the top.
- **Course user names without the avatar's letters:** the Sagar Mein Yog name was read with its avatar's two letters
  ("SH Syed Hussain Askar"). Page Helper 1.19.2 and the app now drop them whichever letters the avatar shows. Profiles
  already saved with the letters still match the page, and show the name only on the computer, the phones and AMC; their
  saved certificates are found as before. Reload Page Helper in every profile.
- **Sagar Mein Yog in the background:** the course tab no longer has to stay in front. Videos, moving between lessons
  and certificates run while you work in other windows. Before a quiz or assessment is answered, a notice says the
  course comes to the front in 5 seconds, then it does. Reload AutoPilot Page Helper after updating (version 1.17.0).
- **Every browser routine runs in the background:** DGS e-learning, OLP, MarineSamraj and scroll and click keep going in
  their own tab while you work elsewhere, like Sagar Mein Yog. Start each with its tab selected. Scroll and click brings
  the page to the front, after a 5-second notice, only for a click at a picked screen spot.
- **The display stays on for every browser's routine:** with **Keep the display on while running**, a routine still
  running in another browser now keeps the display on after the first browser's routine ends.
- **The tenth module:** after the ninth, the site shows the dashboard's first page again; AutoPilot now turns the pages
  again instead of waiting for Spiritual Wellness (videos) or ending as complete without it (assessments). It never says
  the assessments are finished while one isn't.
- **Certificates:** each PDF is copied to the profile's folder and checked (a whole PDF, and not another module's);
  Chrome's own file stays in Downloads. While Chrome is still writing or checking it AutoPilot waits, a download that
  never arrives is asked for again up to three times, and only then are you asked.
- **DGS without the "debugging this browser" bar:** DGS first tries a plain click on course links and Next. Only if that
  moves nothing does it use Chrome input, which shows that bar. Reload AutoPilot Page Helper (version 1.18.0).
- **SMY videos** never use Chrome's debugger any more, so "started debugging this browser" no longer appears on the
  course. If Chrome refuses to play with sound, AutoPilot asks you to click once on the page, as before. Reload the
  extension in Chrome (1.16.1).
- **Firefox:** AutoPilot Page Helper also loads in Firefox (Sagar Mein Yog and the other routines except DGS). Microsoft
  Edge works like Chrome.
- **AMC sync section** in the desktop sidebar: sync status, answers and run logs waiting, Sync now, and a list of every
  exchange with AMC since AutoPilot started.
- **Help** in the desktop sidebar: how to set up and update the browser extension in Chrome, Edge and Firefox, what each
  routine needs, and fixes for common problems.
- **All AMC items in AMC sync:** the account, Q&A databases, AMC website, admin pages and run logs moved there from
  Settings.
- **Video totals:** each module shows its videos of all its videos (16; Physical Wellness 24, Social Wellness 20), and a
  person their videos of all 172, on the phone and on the desktop.
- **New answers** that AMC adds by itself are recognised, and reviewers see them on the phone as "Added automatically".
- **Failed attempts** are recorded under their module ("Economic Wellness", not "Economic Wellness NOT").
- **Sagar Mein Yog:** the playback speed setting is gone; the course plays its videos at 1× only.
- **Shorter status messages** while a routine runs; extra notes show on their own line.
- **AutoPilot icon** on the browser extension, so it is easy to find in the toolbar.
- **Phone:** the filters of SMY progress are compact menus.
- **Desktop:** the routine picker, Start and Stop are no longer in the top bar; use the Routines page or the hot key.
- **Phone:** SMY progress is redesigned (a card per person, and their figures, computers and module steps), every tab
  but the first has a back arrow, and a tapped tab lights up at once.

## [1.17.0] - 2026-12-01

- **SMY progress per module:** each module's real video count (finished videos of all, including those finished
  earlier on the site), quizzes done of the module's quizzes, quiz answers learned, assessment attempts and best
  score, shown on the run screen and in saved progress, and sent to Cosmos about a second after each video, quiz and
  assessment.
- **Quiz corrections:** when a practice quiz shows the correct answer, it replaces a wrong saved one (a Cosmos answer
  included) and goes to Cosmos for review.
- **Stalled page:** with no progress for 5 minutes (was 10), the Chrome tab is reloaded, in a chapter quiz too, never
  during a module assessment.
- **Certificates:** at the end of a run with automatic certificates, once all ten assessments are passed, AutoPilot
  checks that all ten certificates are in the profile's folder and sends that to Cosmos.
- The SMY routine no longer offers a Q&A bank choice; it always uses the SMY bank from Cosmos. Older routine files
  still open.

## [1.16.0] - 2026-12-01

- **Routines are back on Android.** The Android app has Routines and Activity again (the auto-clicker), next to SMY
  progress, Review (reviewers) and Settings; Account opens from the button on SMY progress. iPhone stays a monitor.
- **Several accounts on a phone.** Account → Add account keeps the signed-in account and signs in another, for example
  an AutoPilot Reviewer and an AutoPilot User; switch between them without a password. Signing out ends only that
  account, and the next kept one takes over. The admin approves the phone once for each account. Desktop keeps one.

## [1.15.0] - 2026-12-01

- **Phones are a monitor.** AutoPilot on Android and iPhone now shows SMY progress, Review and Account instead of
  routines (which run on Mac and Windows). An AutoPilot user sees the profiles their own computers sent, with each
  person's progress from every computer, and can filter by computer; a reviewer sees every profile and can review Q&A
  (answers waiting, the database and the copies) as on the Cosmos website. The admin is asked to use the Cosmos app.
- iPhone signs in to Cosmos: the session is kept in the Keychain on this device only. Each phone, like each computer,
  is approved by the admin in Cosmos.

## [1.14.0] - 2026-12-01

- Cosmos: while signed in, each Sagar Mein Yog profile's progress (per module: videos done, quizzes done, assessment
  passed and best score, certificate saved) is sent to Cosmos after each progress check and sync, so the admin and the
  AutoPilot reviewers see every profile together. Only that summary leaves the computer.

## [1.13.0] - 2026-12-01

- Cosmos sign-in: the password the admin gives is used as given, with no request to change it, and every password
  field has an eye button to show or hide what was typed.

## [1.12.1] - 2026-12-01

- The back button is the iPhone-style chevron alone, without the word "Back", on every screen except Home.

## [1.12.0] - 2026-11-30

- AutoPilot now talks to its own namespace on Cosmos, `/api/apps/autopilot/v1` (contract 07), where only AutoPilot's sign-ins are accepted. Nothing changes for you; older AutoPilot builds keep working on the shared paths.

## [1.11.0] - 2026-11-30

- **Your answers help correct Cosmos.** About once an hour, after a sync, AutoPilot sends Cosmos the answers in which it differs from Cosmos (only those, with whether you confirmed them) as your account's copy. The admin and AutoPilot reviewers compare everyone's copies and decide the right answer; every app then gets it on its next sync. Settings says "Cosmos updated N answers" after a sync that changed some.
- **Signed out promptly.** While signed in, AutoPilot checks in with Cosmos every 15 minutes, so a password changed or reset elsewhere, a removed computer or a disabled account brings back the sign-in screen within 15 minutes, even when the app is idle.
- **iPhone-style back button** on every screen: the chevron and "Back".

## [1.10.0] - 2026-11-30

- **Sign in to Cosmos first.** AutoPilot now opens on **Sign in to Cosmos** and shows nothing else until it is signed in, on Mac, Windows, Linux and Android, because Cosmos keeps the Q&A every app uses. The same screen asks for a new password after a temporary one, offers **Try again** while the admin hasn't approved this computer yet, and says why a session ended. Once signed in the app works offline; signing out, or Cosmos ending the session (30 days unused, 90 days after signing in, the computer removed, the account disabled), brings the screen back, and your routines, history and answers stay.
- **The Q&A databases download by themselves** right after signing in, with progress and **Cancel** in Settings → Cosmos sync; a stopped download carries on at the next start, or with **Continue download**. The Download now / Later question is gone.
- **Android signs in too.** The phone signs in to Cosmos like a computer and needs the admin's approval once (it counts towards the account's computer limit). Its sign-in is sealed with a key held in the Android Keystore. Course routines are still desktop only, so the phone downloads no Q&A.
- A computer without secure storage for the sign-in (Linux without a keyring) shows what to install instead of opening.

## [1.9.1] - 2026-11-30

- Android: the APK is now signed with AutoPilot's own release key instead of a debug key. **Install once by uninstalling the old AutoPilot first** (Android refuses an update signed with a different key; uninstalling removes the phone's routines and history). Later updates install over it as usual.

## [1.9.0] - 2026-11-29

- Q&A is SQLite only: the app no longer reads, imports or creates JSON answer banks. The start-up import from `~/.autopilot/answer-banks` (which ran on every start), **Import JSON with this name** and the old JSON file store are gone; a new installation has no `answer-banks` folder, and an existing one is left as it is and no longer read. Settings shows the **Q&A database folder** instead.
- Q&A banks have plain names instead of file names (`sagarmeinyog-v1`, `oceantg-v1`, `olp-apk-01-v1` … `olp-apk-06-v1`, `olp-apk-multi-answer-reference-v1`, `ces-qa-v1`, `marinesamraj-public-v1`, reserved `dgs-elearning-v1`). Every routine Q&A file is renamed in place on first start (schema version 5, after a `<file>.before-v5.bak` copy; answers, learned and confirmed answers and upload state are kept), saved routines are updated once. Cosmos sync sends the new names and still accepts an old one.
- Routine options: the Q&A bank is now picked from the banks in the routine's own database instead of typed as a file name.
- Developer tooling: `./dev merge-answer-bank` (which merged synced JSON answer banks) is removed.
- The Q&A databases no longer ship with the app: all Q&A comes from Cosmos. The installer is about 20 MB smaller (macOS DMG 149.0 MB → 129.4 MB; the Windows MSI and Linux DEB shrink by about the same). After you sign in to Cosmos sync for the first time, AutoPilot offers to download the four databases (Sagar Mein Yog, Ocean Learning Platform, Seagull CES, MarineSamraj; about 59,000 entries, roughly 50 MB of data): **Download now** or **Later**, and your choice is remembered. Later leaves **Download Q&A databases** in Settings → Cosmos sync, which also shows the download's progress and can cancel it; a cancelled or interrupted download continues where it stopped.
- Course routines (Sagar Mein Yog, OLP, Seagull, MarineSamraj) don't start until their Q&A database is downloaded, and say so with a button that opens Settings. Click and scroll routines, and DGS, are unaffected.
- Updating keeps your Q&A: an installation that already has its databases downloads nothing, keeps every learned answer and keeps syncing as before, and its course routines keep working even if you never sign in.

## [1.8.1] - 2026-11-28

- Sagar Mein Yog: a stuck run reloads its course tab only during normal module navigation (the dashboard, a module page or a video lesson) and only after 10 minutes without progress (was 90 seconds). No page is ever reloaded anywhere in an assessment or quiz, from opening it until you are back on a module page after its result. The five-minute stall alert still comes first.

## [1.8.0] - 2026-11-28

- Windows 10: a dark window frame now also works on Windows 10 releases before 20H1, and the documentation says what Windows 10 needs (nothing extra) and that it isn't tested yet.
- Sagar Mein Yog: a run that stops moving for 90 seconds (outside a wait for you, a timed wait or an assessment) now reloads the course tab once by itself and carries on from the page shown, instead of waiting for you to refresh it. Assessment, quiz and result pages are never reloaded, so nothing is answered or submitted twice; if the reload doesn't help, the five-minute stall alert follows as before. Every step is in the run log.
- Sagar Mein Yog: reloading or updating the Chrome extension no longer needs a refresh of the course tab: the extension puts its course script back into open course tabs, and into a course tab that stops answering during a run.
- Sagar Mein Yog: a run no longer slows to one step a minute when Chrome's window is hidden, minimised or covered (Chrome slows such tabs' timers; the extension now wakes the course tab every second).
- Sagar Mein Yog: a video that says it's playing but whose time stands still for 20 seconds is paused and played again, and when Chrome blocks playback with sound the run says to click once on the page. The run log records why a play request failed.
- Chrome link: messages from the extension are queued in the app, so a slow database write no longer drops page snapshots or action replies (a dropped reply used to leave a run waiting until the page was refreshed), and one failing message no longer stops all later ones. The extension gives up on requests that never get an answer and asks again.
- Chrome extension 1.16.0 (adds the `scripting` permission, used only for sagarmeinyog.com tabs). Reload AutoPilot Page Helper in `chrome://extensions` once after updating.

## [1.7.2] - 2026-11-28

- New app icon on every platform (macOS, Windows, Linux, Android and the in-app mark), drawn from one source, `desktopApp/app-icons/AutoPilot.svg`. Android 8 and later get an adaptive icon that follows the launcher's shape, and Android 13 and later can show it as a themed icon.

## [1.7.1] - 2026-11-28

- Android: each release now has its own build number (the same build Cosmos lists), so a newer APK always installs over the older one.
- Android: Settings no longer shows the desktop-only pointer safety switches and keyboard shortcuts, and its privacy note describes the phone.

## [1.7.0] - 2026-11-28

- Cosmos is the source of truth for every approved Q&A entry, not only admin corrections: a downloaded entry's answer replaces the bundled and learned answers for its question, and app updates or automatic saves never bring the old answer back. Answers for questions Cosmos doesn't have are kept (confirmed ones are still sent for review), and an answer you confirm that disagrees stays in use until the admin acts. Each routine file downloads every entry once more after this update so earlier downloads follow the new rule.
- Each sync now sends this computer's answers before downloading, so a confirmed answer that differs from Cosmos reaches the admin's review before Cosmos's answer replaces it.
- An answer you confirm that disagrees with a Cosmos admin correction is now submitted to Cosmos (as a conflict for the admin to review) while it stays in use on this computer until the admin changes the entry; such answers kept back by earlier versions are submitted once. Automatic saves still never override or upload against a correction.

## [1.6.1] - 2026-11-28

- Questions containing the micro sign `µ` (15 bundled OLP and Seagull questions) are found again: the bundled Q&A files are rebuilt with the app's own lowercasing instead of case folding, and routine Q&A files move to schema version 4, which repairs the stored keys in place (after a backup copy), merging any duplicate the app had created and keeping learned answers.

## [1.6.0] - 2026-11-28

- Cosmos admin corrections win: an entry Cosmos marks `authoritative` replaces the bundled, learned and earlier Cosmos answers for its question, and app updates, legacy imports and later downloads never bring the old answer back. Routine Q&A files move to schema version 3 (in place, after a backup copy).

## [1.5.1] - 2026-11-28

- Publishing builds the Linux DEB on the home server when Legion's Debian VM can't build or hand it over, so every release is hosted for all four platforms.

- Publishing fetches installers with a resumable download that picks up where a dropped connection stopped (Legion's link drops long transfers).

## [1.5.0] - 2026-11-28

- Removed: the authenticator-code step when the admin signs in to Cosmos (Cosmos no longer asks for one).
- Publishing copies installers over a fresh SSH connection each time; a stale shared connection to Legion made every copy fail (the 1.4.0 MSI was added by hand).

## [1.4.0] - 2026-11-28

- The Cosmos admin signs in with a code from an authenticator app (or a recovery code) after the password; Settings asks for it, says when a code didn't work, and explains when two-step sign-in still needs setting up on the server.

## [1.3.1] - 2026-11-28

- Publishing copies the Windows MSI and Linux DEB back to the Mac (the copy helper was only defined for desktop commands, so 1.3.0 shipped macOS and Android only).

## [1.3.0] - 2026-11-28

- Publishing copies the Windows and Linux installers back again (the copy step could not be found, so both were left out of 1.2.2).
- The sync service is now called Cosmos and lives at `https://cosmos.naikio.in`; everyone signs in again once, and the first sync downloads the approved answers again.
- Signing in to Cosmos sends an anonymous ID for this computer (a hash; the computer's own identifier never leaves it), and a new computer waits for the admin's approval, with Try again.
- Settings explains when the admin removed this computer or disabled the account, and asks for a new password after signing in with a temporary one.
- Open Cosmos signs your default browser in to the Cosmos website with a one-time link.
- The admin manages Cosmos from Settings: Accounts (create with a machine limit and a temporary password shown once, edit, disable or enable, reset password) and Machines (approve or revoke computers, waiting ones first).
## [1.2.2] - 2026-11-28

- Windows builds use IPv4 for Gradle, JDK and dependency downloads, so a machine without working IPv6 no longer times out.
- Publishing retries copying a finished installer back to the Mac up to three times.
## [1.2.1] - 2026-11-28

- Copying a DEB back to the Mac reads its package name, version and architecture correctly on Debian 13.
- Release DEBs are built on Legion's x86-64 Debian VM (`./dev build legion-linux`), so Linux PCs get an x86-64 package and the home server only serves.
- Gradle waits up to two minutes to download itself, so a slow first download no longer stops the Windows build.

## [1.2.0] - 2026-11-28

- Every routine run is logged on this computer (steps, timings, video and page state; never page text or answers) and uploaded to Cosmos while signed in.
- Settings shows how many run logs wait to upload, and opens the logs folder.
- Settings → About offers a newer published version, with Install.
- Toolchain on the newest LTS releases: JDK 25 LTS (Microsoft build) for every build machine, Gradle 9.9.3, Ktor 3.6.2.
- `./dev version` reads the current version again (a quoting error stopped every release).
- `./dev publish` builds every installer and publishes it to Cosmos downloads; `./dev version` runs it.
