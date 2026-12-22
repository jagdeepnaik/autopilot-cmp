# Live assessment API

> **Generated copy, do not edit.** The source is the AMC–AutoPilot hub: `~/Projects/Agents/AmcAutoPilotHub/docs/shared/09_LIVE_ASSESSMENT_API.md`. Edit it there; `tools/sync_shared_docs.py` regenerates this file.

Last checked: 22 December 2026 (MarineSamraj routine retired; before that 5 December 2026: starts set for later, silent runs end). Owner: AMC (the server owns the contract; AutoPilot adapts to it).

While AutoPilot answers a Sagar Mein Yog assessment on a computer, the account that owns that computer can watch it live
on its phones and answer the questions the Q&A bank doesn't have (owner decision, 2 December 2026). Off by default, a
setting of the SMY routine.

## The rules

- **Only the account that owns the computer.** Its computers and its phones, nobody else: a reviewer, the admin or any
  other account gets `404` for every id and no event.
- **AutoPilot never guesses.** A phone chooses one of the options the page shows. The computer uses it only while the
  same question with the same options is on the page.
- **The first answer wins.** Later ones get `409 ALREADY_ANSWERED`.
- **AMC keeps it 7 days.** The person's name is encrypted; the question and its options are stored as sent.
- **An answer is not approved by this.** It reaches the shared bank only as an ordinary submission for review
  ([01](01_QA_SYNC_API.md)).
- All routes are in AutoPilot's namespace ([07](07_AUTOPILOT_API_V1.md)), `/api/apps/autopilot/v1/live`, with an app
  session. A phone is a machine whose platform is `android` or `ios`; every other machine is a computer. No push service
  is used: a phone must be connected to be told.

## The connection

`GET /live/stream` answers `text/event-stream` and stays open. AMC sends a comment (`: beat`) every 15 seconds and checks
the session then: a revoked machine, a disabled account or a sign-out ends the stream. An app that hears nothing for 35
seconds reconnects. At most 10 connections an account (`429 TOO_MANY_STREAMS`). AMC restarting ends every stream.

| Event | To | Data |
| --- | --- | --- |
| `snapshot` | the app, first on every connection | `{ "sessions": [Session], "questions": [Question] }`: a phone, every open assessment of the account; a computer, its own. Nothing is lost while disconnected |
| `session` | phones | `{ "session": Session }`: started, changed or ended |
| `ask` | phones | `{ "question": Question }`: needs an answer now |
| `question` | phones | `{ "question": Question }`: answered, settled, withdrawn, or known from the bank |
| `check` | phones | `{ "nonce" }`: answer with `POST /live/checks/:nonce` at once |
| `answer` | the computer | `{ "question": Question }`: a phone answered |
| `run` | phones | `{ "run": Run }`: a routine started, changed or ended ([Runs](#runs-and-refresh)) |
| `command` | phones, and the computer the command is for | `{ "command": Command }`: asked, then done, refused or expired |

The `snapshot` also has `runs` (a phone: every open run of the account, and runs ended in the last hour; a computer:
its own open runs) and `commands` (a phone: none; a computer: its own pending commands).

`Session`: `{ "id", "profileName", "computer", "module", "phase", "computerConnected", "startedAt", "updatedAt",
"endedAt" }`; `phase` is `waiting`, `assessment` or `finished`.

`Question`: `{ "id", "sessionId", "module", "question", "questionKey", "options": [text], "number", "total", "status",
"source", "chosen", "askedAt", "answeredAt", "settledAt" }`. `status` is `open`, `answered` (a phone chose, the computer
hasn't used it yet), `done` or `withdrawn`; `source` is `bank`, `remote`, `manual` or null; `chosen` is the option's index.

## The computer

| Route | Body | Answer |
| --- | --- | --- |
| `POST /live/sessions` | `{ "clientId": uuid, "profileName", "module", "runKey"? }` | `201 { "session" }`. The same `clientId` answers the same session. An older open session of this computer with the same `runKey` ends (none sent: the older one without a `runKey`), so a computer running routines in several browsers keeps one session per browser. A phone gets `403 COMPUTERS_ONLY` |
| `PUT /live/sessions/:id/state` | `{ "module", "phase" }` | `200 { "session" }` |
| `POST /live/sessions/:id/check` | `{}` | `200 { "ready": boolean }` after at most 5 seconds: true only when a phone answered this check |
| `POST /live/sessions/:id/questions` | `{ "clientId": uuid, "module", "question", "questionKey", "options", "number"?, "total"?, "source"?, "chosen"? }` | `201 { "question" }`. Without `source` and `chosen` the phones are asked; with them (`bank` or `manual`) it is only shown. The same `clientId` is never asked twice |
| `POST /live/questions/:id/settle` | `{ "outcome": "done", "source", "chosen" }` or `{ "outcome": "withdrawn" }` | `200 { "question" }`; the first settle stands |
| `POST /live/sessions/:id/end` | `{}` | `200 { "session" }`; open questions are withdrawn |

**Before each assessment** the computer needs its own stream open and `ready: true`; otherwise it waits and says why.
**During it** the computer checks again every 15 seconds and shows when no phone answers. A question already asked stays
open through a lost connection; the local alert plays and the question can be answered on the page (`manual`).

## The phones

| Route | Body | Answer |
| --- | --- | --- |
| `POST /live/checks/:nonce` | `{}` | `200 { "acknowledged": boolean }`; false when the check is over |
| `POST /live/questions/:id/answer` | `{ "option": index }` | `200 { "question" }`; the same phone sending the same answer again is accepted. `400 UNKNOWN_OPTION`, `403 PHONES_ONLY`, `404`, `409 ALREADY_ANSWERED`, `409 SESSION_ENDED` |

## Runs and refresh

Added on 4 December 2026 (owner request): the phones see every routine running on the account's computers, are told
when one needs the person, and can ask the computer to refresh a stopped run's course page.

`Run`: `{ "id", "clientId", "profileName", "computer", "computerConnected", "browser", "routine", "module", "phase",
"detail", "refreshAllowed", "movedAt", "startsAt", "startedAt", "updatedAt", "endedAt" }`.
- `routine` is `smy`, `dgs` or `olp`. AutoPilot 1.23.7 and older may still send the retired `marinesamraj`
  ([Retired routines](#retired-routines)).
- `phase` is `waiting` ([Starts set for later](#starts-set-for-later)), `learning`, `waitingForTurn`, `assessment`,
  `needsYou`, `stalled`, `failed` or `finished`.
- `refreshAllowed` is false while the run is in an assessment.
- `movedAt` is when the run last made progress.
- `profileName` is encrypted at rest; `browser`, `module` and `detail` are stored as sent.

`Command`: `{ "id", "runId", "kind", "status", "reason", "requestedAt", "settledAt" }`.
- `kind` is `refresh` or `approve` ([Approvals](#approvals-and-answer-counts)).
- `status` is `pending`, `done`, `refused` or `expired`.
- `reason` is the computer's short words, or null.

| Route | Who | Body | Answer |
| --- | --- | --- | --- |
| `PUT /live/runs/:clientId` | the computer | `{ "profileName"?, "browser"?, "routine", "module"?, "phase", "detail"?, "refreshAllowed", "movedAt"?, "startsAt"? }` | `200 { "run" }`. Creates or updates this computer's run with that `clientId` (a UUID); a run that had ended opens again. Sent on every change and at least every 60 seconds while it runs |
| `DELETE /live/runs/:clientId` | the computer | | `200 { "run" }` with `phase: "finished"`; its pending commands expire. Asking again answers the same |
| `POST /live/runs/:id/refresh` | a phone | `{}` | `202 { "command" }`. `409 RUN_ENDED`; `409 REFRESH_NOT_ALLOWED` while `refreshAllowed` is false; `429 TOO_SOON` within 60 seconds of the run's last refresh command. A pending command for the run is answered again instead of a new one |
| `POST /live/commands/:id/result` | the computer the run belongs to | `{ "outcome": "done" \| "refused", "reason"? }` | `200 { "command" }`; the first result stands. `404` for another computer's command |

- A command not answered within 30 seconds becomes `expired`.
- The computer checks again before refreshing, and refuses while it is in an assessment (an assessment page open,
  the assessment turn held, a question waiting, a submit or retry under way, a certificate being saved). It
  refreshes only that run's course tab, the same way its own recovery does.
- **Phones notify** for `needsYou`, `stalled` and `failed`, and for an `ask`, while AutoPilot is open on the phone.
  No push service is used.
- **A `PUT` replaces the run's whole state.** An optional field left out becomes null.
    - `phase: "finished"` ends the run like `DELETE`; a later `PUT` opens it again with the same id.
    - `refreshAllowed` is stored as false whenever `phase` is `assessment`.
- **Commands.**
    - A run has at most one pending command of each kind.
    - A pending command older than 30 seconds is also expired on the next refresh or when its computer reconnects, so
      a restart of AMC never leaves one pending.
    - `TOO_SOON` counts from the run's last refresh command, whatever became of it.
    - A result for a settled or expired command answers the stored command.
- More than 10 open runs on one computer get `429 TOO_MANY_RUNS`. `runKey` is 1 to 100 characters; a command's
  `reason` is at most 200.
- **A run its computer stops reporting ends.** A run (waiting ones too) not sent for 5 minutes is ended as if its
  computer had sent `DELETE` (`phase: "finished"`, its pending commands expire, phones get the `run` event); the
  computer's next `PUT` opens it again. This covers an app closed or a computer that lost its connection mid-run.
- Runs are deleted 7 days after their last change, with their commands.

## Retired routines

Owner decision, 22 December 2026: MarineSamraj is not part of AMC any more. An older AutoPilot may still report a run
with `routine: "marinesamraj"`. AMC accepts the body, stores nothing and answers `200 { "run" }` with a run that has
`phase: "finished"` and an `endedAt`, so the app and its other runs carry on. No phone or website page lists such a run,
and a `DELETE /live/runs/:clientId` for it answers `404`, as for any run AMC does not hold. Runs stored before the
retirement stay in the database (the database still allows the value) and are no longer shown.

## Approvals and answer counts

Added on 4 December 2026 (owner request): every approval a run waits for, from the start of a course to its end, can be
given from a phone, and the phones and the computer show where the run's answers came from. Both are optional fields of
`Run`; a computer that doesn't send them is unchanged.

`Run` gains two fields, sent by the computer in its `PUT` and stored as sent (JSON):

- `approval`: null, or what the run is waiting for the person to decide:
  `{ "token", "kind", "module", "text", "choices": [{ "id", "label" }] }`.
    - `token` (1 to 200 characters) names this one decision; a new decision has a new token.
    - `kind` is `startAssessments` (begin the round of assessments after the videos), `startAssessment` (one module's
      attempt), `submitAssessment`, `retryAssessment` (after a fail), `certificateDownloaded`, `saveAnswer` (an answer
      picked in the browser) or `chooseProfile` (which saved profile the signed-in person is).
    - `module` is null or at most 200 characters; `text` is the question put to the person, at most 500.
    - `choices` are 1 to 10, in the order shown; `id` 1 to 100 characters, different from each other; `label` 1 to 100.
- `answers`: null, or `{ "assessment", "learned" }`.
    - `assessment` is null, or the open assessment's answers so far: `{ "module", "total", "bank", "phone",
      "browser" }`. `total` is the number of questions (null when unknown); the others count the questions answered
      from the Q&A bank, from a phone, and in the browser. Whole numbers 0 to 500.
    - `learned` lists the answers this run saved to its Q&A bank, by where they came from: at most 50 of
      `{ "source", "from", "count" }`. `source` is `quiz` (a chapter quiz's feedback), `assessment` (an assessment's
      review after a fail), `phone` or `browser`; `from` names the quiz or assessment (1 to 200 characters); `count` is
      1 to 5,000.

`Command` gains `token` and `choice` (null for `refresh`). `kind` is now `refresh` or `approve`.

| Route | Who | Body | Answer |
| --- | --- | --- | --- |
| `POST /live/runs/:id/approve` | a phone | `{ "token", "choice" }` | `202 { "command" }` with `kind: "approve"`. `409 RUN_ENDED`; `409 APPROVAL_CHANGED` when the run's `approval` is null, has another token, or has no choice with that `id`; `409 COMMAND_PENDING` while another `approve` for the run is pending with a different token or choice. The same pending one is answered again |

- **A run has at most one pending command of each kind**, so a refresh never blocks an approval.
- The computer checks again before acting: it refuses (`reason`, for example "Already decided on the computer") when the
  decision is no longer open, and answers `done` once it has acted. Whichever side decides first wins; the other side's
  prompt closes with the run's next `PUT`.
- A `refresh` command keeps its rules (`TOO_SOON`, `REFRESH_NOT_ALLOWED`); an `approve` has neither.
- The computer sends a `PUT` within a second of an approval opening or closing, so the phones see it at once.

## Starts set for later

Added on 5 December 2026 (owner request): a computer can be told to start a routine in one of its browsers later (now,
in 45 minutes, at 1:30 and so on, once). The phones and the website show each start waiting for its time, with a
countdown, beside the runs going now.

- The computer reports a waiting start as a run with `phase: "waiting"` and `startsAt` (an ISO 8601 time, at most 24
  hours ahead), through the same `PUT /live/runs/:clientId`, with its own `clientId`. `browser` names the browser it
  will start in. `refreshAllowed` is stored as false.
- `startsAt` is required when `phase` is `waiting` (`400 STARTS_AT_REQUIRED`; more than a minute in the past or more
  than 24 hours ahead: `400 STARTS_AT_OUT_OF_RANGE`) and ignored otherwise (stored as null). Any other phase with
  `startsAt` is accepted and the field dropped, so a run moves on with one `PUT`.
- When the start is cancelled, the computer sends `DELETE` for that `clientId` (the run ends as `finished`).
- When its time comes, the computer moves that same run on: the next `PUT` has the run's real phase (`learning` and so
  on) and the run carries on as any other. A start that couldn't happen ends with `DELETE`.
- A waiting run is not counted as one of a computer's 10 open runs. Its pending commands work as for any run;
  `POST /live/runs/:id/refresh` answers `409 REFRESH_NOT_ALLOWED`.
- Phones and the website show a computer's runs grouped by `computer`, with one tab per `browser` when there is more
  than one, and a countdown to `startsAt` for a waiting run.

## Limits

Question 4,000 characters; 2 to 20 different options of 1,000; 500 questions a session; 6,000 live requests and 300
connections per account in 15 minutes, and apart from those 300 phone decisions (`approve`, `refresh`, `answer`), so a
busy computer never blocks a phone (5 December 2026; it was 1,500 in all). A computer sends a run's status text and
counts at most every 5 seconds and an assessment's phase once it has held for 2 seconds; a decision, phase or module
change goes at once. A run: `profileName` and `browser` 200 characters, `module` 200, `detail` 500;
at most 10 open runs per computer.
