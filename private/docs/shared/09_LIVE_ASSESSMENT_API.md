# Live assessment API

> **Generated copy, do not edit.** The source is the AMC–AutoPilot hub: `~/Projects/Agents/AmcAutoPilotHub/docs/shared/09_LIVE_ASSESSMENT_API.md`. Edit it there; `tools/sync_shared_docs.py` regenerates this file.

Last checked: 4 December 2026. Owner: AMC (the server owns the contract; AutoPilot adapts to it).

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
"detail", "refreshAllowed", "movedAt", "startedAt", "updatedAt", "endedAt" }`.
- `routine` is `smy`, `dgs`, `olp` or `marinesamraj`.
- `phase` is `learning`, `waitingForTurn`, `assessment`, `needsYou`, `stalled`, `failed` or `finished`.
- `refreshAllowed` is false while the run is in an assessment.
- `movedAt` is when the run last made progress.
- `profileName` is encrypted at rest; `browser`, `module` and `detail` are stored as sent.

`Command`: `{ "id", "runId", "kind", "status", "reason", "requestedAt", "settledAt" }`.
- `kind` is `refresh`.
- `status` is `pending`, `done`, `refused` or `expired`.
- `reason` is the computer's short words, or null.

| Route | Who | Body | Answer |
| --- | --- | --- | --- |
| `PUT /live/runs/:clientId` | the computer | `{ "profileName"?, "browser"?, "routine", "module"?, "phase", "detail"?, "refreshAllowed", "movedAt"? }` | `200 { "run" }`. Creates or updates this computer's run with that `clientId` (a UUID); a run that had ended opens again. Sent on every change and at least every 60 seconds while it runs |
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
    - A run has at most one pending command.
    - A pending command older than 30 seconds is also expired on the next refresh or when its computer reconnects, so
      a restart of AMC never leaves one pending.
    - `TOO_SOON` counts from the run's last refresh command, whatever became of it.
    - A result for a settled or expired command answers the stored command.
- More than 10 open runs on one computer get `429 TOO_MANY_RUNS`. `runKey` is 1 to 100 characters; a command's
  `reason` is at most 200.
- Runs are deleted 7 days after their last change, with their commands.

## Limits

Question 4,000 characters; 2 to 20 different options of 1,000; 500 questions a session; 1,500 live requests and 300
connections per account in 15 minutes. A run: `profileName` and `browser` 200 characters, `module` 200, `detail` 500;
at most 10 open runs per computer.
