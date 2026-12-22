# Q&A sync API contract

> **Generated copy, do not edit.** The source is the AMC–AutoPilot hub: `~/Projects/Agents/AmcAutoPilotHub/docs/shared/01_QA_SYNC_API.md`. Edit it there; `tools/sync_shared_docs.py` regenerates this file.

Last checked: 22 December 2026 (MarineSamraj retired). Owner: AMC (the server owns the contract; AutoPilot adapts to it).

AutoPilot desktop apps share their routine question-and-answer banks through AMC (`https://amc.naikio.in`).
Every app downloads the **approved** answers; answers an app learns go to AMC as **submissions**. One that answers a
new question and disagrees with nothing is approved at once (owner decision, 2 December 2026); any other waits for the
admin or a reviewer. Only the Q&A banks sync: course progress, routines, run
history, accounts on course sites and anything typed stay on the computer.

On this page:

- [Overview](#overview)
- [Signing in](#signing-in)
- [Banks and entries](#banks-and-entries)
- [Retired banks](#retired-banks)
- [Downloading approved entries](#downloading-approved-entries)
- [Submitting learned answers](#submitting-learned-answers)
- [Reviewing submissions (AMC website)](#reviewing-submissions-amc-website)
- [Correcting the database (admin)](#correcting-the-database-admin)
- [Downloading the databases (admin)](#downloading-the-databases-admin)
- [Seeding the server](#seeding-the-server)
- [Errors](#errors)
- [Rules both sides follow](#rules-both-sides-follow)

## Overview

```text
AutoPilot (desktop) ──HTTPS──> amc.naikio.in /api ──> AMC backend (Express) ──> PostgreSQL
   local <routine>.db              ▲
   (approved + learned)            └── AMC website: admins review submissions
```

- All routes are under `/api` on `https://amc.naikio.in`. Requests and responses are JSON (`UTF-8`).
- AutoPilot requires an AMC sign-in as its first screen, on every platform (owner decision, 1 December 2026; see
  [04_SIGN_IN_AND_SESSIONS.md](04_SIGN_IN_AND_SESSIONS.md#the-autopilot-app-on-a-computer-or-phone)). Before it, the
  app sends nothing about Q&A; after the first sign-in on a computer it downloads every bank at once. Signed in, it
  works offline with the answers already on the computer.
- AutoPilot sends `X-AutoPilot-App-Version: <SemVer identity>` (for example `1.1.0+build.165.ga542753`) on every
  request. AMC records it with submissions; it never rejects a request because of it (yet).

## Signing in

Apps use their own token pair; the website keeps its cookie sign-in unchanged.

| Route | Body | Response `200` |
| --- | --- | --- |
| `POST /api/auth/app/login` | `{ "email", "password", "deviceName" }` | `AppSession` |
| `POST /api/auth/app/refresh` | `{ "refreshToken" }` | `AppSession` |
| `POST /api/auth/app/logout` | `{ "refreshToken" }` | `204`, no body |

```json
{
    "accessToken": "<JWT>",
    "accessTokenExpiresIn": 900,
    "refreshToken": "<opaque, 64 hex characters or more>",
    "refreshTokenExpiresAt": "2027-02-26T10:00:00.000Z",
    "user": { "id": "u_123", "name": "Jagdeep", "role": "seafarer", "canReviewQa": false }
}
```

- `user.canReviewQa`: the admin or an AutoPilot reviewer
  ([06](06_QA_COPIES_AND_REVIEW_API.md#the-reviewer-permission)), as at this sign-in or refresh. The review routes read
  the permission again on every request, so it is a hint for what to show, never a grant.

- **Access token:** sent as `Authorization: Bearer <accessToken>`; valid 15 minutes.
- **Refresh token:** valid 90 days, and 30 days unused. Each refresh returns a **new** refresh token and retires the
  old one. Presenting a retired token again revokes that whole session (reuse detection) and returns `401`, with one
  exception: the token retired by the **most recent** refresh is accepted again for 60 seconds, so a reply lost on a
  bad connection can be retried. That retry rotates once more from the newest token and retires both.
- **Storage:** AutoPilot keeps the refresh token only in platform secure storage, and the access token only in
  memory. Neither appears in logs, preferences, Room or exported files.
- **Failure:** wrong email or password returns `401 { "error": "Invalid email or password" }`, the same for an unknown
  account. Login and refresh are rate-limited (`429`).
- `deviceName` is free text up to 60 characters chosen by the app (for example `AutoPilot on MacBook`), shown to the
  account holder. It is not an identifier.

## Banks and entries

A **bank** is one routine's Q&A database. Keys are fixed:

| Bank key | AutoPilot file | Routine | Bank name a learned answer is saved under |
| --- | --- | --- | --- |
| `smy` | `smy.db` | Sagar Mein Yog | `sagarmeinyog-v1` |
| `olp` | `olp.db` | Ocean Learning Platform | `oceantg-v1` |
| `seagull` | `seagull.db` | Seagull CES | `ces-qa-v1` |

The bank `marinesamraj` (MarineSamraj) was retired on 22 December 2026: [Retired banks](#retired-banks).

An **entry** is one question with its options and its accepted answers. Its identity is
`(bank, bankName, module, questionKey)`, the same as the unique key of `qa_questions` in AutoPilot's files.

- **`bankName`** is the `bank_name` the question has in AutoPilot's file (one routine file can hold several, for
  example the `olp-apk-…` banks inside `olp.db`). It is a plain name, never a file name: lowercase letters, digits
  and hyphens, ending in `-v<number>` (regular expression `^[a-z0-9]+(-[a-z0-9]+)*-v[0-9]+$`, at most 200 characters).
- **Bank names before 1.9.0** (owner decision, 29 November 2026: SQLite is the only Q&A store, no JSON anywhere). The
  names used to be old JSON file names. They were renamed everywhere (AMC's database, the bundled SQLite files and
  every computer's files, in place with a backup):

    | Old name | New name |
    | --- | --- |
    | `sagarmeinyog-ver-1.0.json` | `sagarmeinyog-v1` |
    | `oceantg-ver-1.0.json` | `oceantg-v1` |
    | `olp-apk-01-ver-1.0.json` … `olp-apk-06-ver-1.0.json` | `olp-apk-01-v1` … `olp-apk-06-v1` |
    | `olp-apk-multi-answer-reference-ver-1.0.json` | `olp-apk-multi-answer-reference-v1` |
    | `ces_qa.db` | `ces-qa-v1` |
    | `marinesamraj-public-ver-1.0.json` | `marinesamraj-public-v1` |
    | `dgs-elearning-ver-1.0.json` | `dgs-elearning-v1` (reserved; no entries yet) |

    The rule for any other old name: drop `.json` or `.db`, turn `-ver-<major>.<minor>` into `-v<major>`, and replace
    `_` with `-`. **Compatibility:** AMC accepts an old name anywhere a `bankName` is sent and stores the new one. It
    answers old names to an app whose `X-AutoPilot-App-Version` is below `1.9.0` (or missing), so an older app keeps
    syncing, and new names to 1.9.0 and later. The website shows only new names.
- **`questionKey`** is AutoPilot's key for a question **and its set of options**: the SHA-256 (lowercase hex) of the
  normalised question, `U+001F`, then the normalised option texts sorted and joined with `U+001E`. So two questions
  with the same wording but different options are different entries.
- **`answerKey`** is AutoPilot's key for one accepted answer of that question (`qa_answers.answer_key`): the
  normalised answer text, for example `shipyard manager`. It is not a hash.
- **The text rules** (AutoPilot's `QuestionAnswerText`), used by both sides:
    - `normalize(t)`: replace U+00A0 with a space, collapse every run of whitespace to one space, trim, then lowercase
      (Unicode default lowercasing, not locale-specific).
    - `optionText(t)`: replace U+00A0 with a space, trim, then remove one leading display label matching
      `^\d+[.)]\s+` (for example `2. ` or `3) `, but not `2.1`).
    - `normalizedOption(t) = normalize(optionText(t))`.
    - `questionKey = sha256hex(normalize(question) + U+001F + sorted(normalizedOption(each option)).join(U+001E))`.
    - `answerKey(answer) = normalize(answer)`.
- Lowercasing is plain Unicode lowercasing (Kotlin `lowercase()`, JavaScript `toLowerCase()`), **not** case folding:
  the micro sign `µ` (U+00B5) stays `µ`. Python's `casefold()` changes it and must not be used.
- AMC compares keys byte for byte. It computes them only for admin corrections and problem checks below, with exactly
  these rules. Changing a rule is a breaking change to this contract.
- **Revision:** every change to an entry (approval, new answer, retirement) gives it a new `revision`, a number that
  only grows across the whole server. Apps remember the highest revision they have seen per bank.

`Entry`:

```json
{
    "id": "e_8f2c…",
    "bank": "smy",
    "bankName": "sagarmeinyog-v1",
    "module": "Module 3",
    "question": "What is the minimum …?",
    "questionKey": "8c9fb984…",
    "options": [
        { "position": 1, "text": "Two" },
        { "position": 2, "text": "Three" }
    ],
    "answers": [{ "text": "Three", "answerKey": "three" }],
    "source": "bundled",
    "status": "approved",
    "authoritative": false,
    "revision": 1042,
    "updatedAt": "2026-11-28T09:12:00.000Z"
}
```

- `source`: `bundled` (from AutoPilot's audited sources) or `learned` (approved from a submission).
- `status`: `approved`, or `retired` when an admin withdraws the entry. Apps delete retired entries they got from
  AMC; they never delete their own bundled or learned answers because of it.

## Retired banks

Owner decision, 22 December 2026: MarineSamraj is not part of AMC any more. AutoPilot 1.23.7 and older still know the
bank `marinesamraj` and may ask for it, so AMC answers it **harmlessly**, without ever failing the request or the app's
other banks:

| Request for a retired bank | Answer |
| --- | --- |
| `GET /api/qa/banks` | The bank is not listed |
| `GET /api/qa/banks/:bank/entries?after=` | `200 { "entries": [], "nextAfter": <after>, "hasMore": false }` |
| `POST /api/qa/banks/:bank/submissions` | `200`, every submission answered `already_known`, nothing stored (the app marks them sent) |
| `PUT /api/qa/banks/:bank/copy` | `200 { "received": <part>, "complete": <part is the last> }`, nothing stored |

- The admin routes (entries, problems, copies, downloads) answer `404 That Q&A bank does not exist.` for a retired bank,
  and the website shows no trace of it. Rows stored before the retirement stay in the database untouched; AMC no longer
  reads, lists or counts them.
- The `marinesamraj` row of the `qa_banks` table stays, because stored rows reference it. A retired key is never
  reused for another bank.
- Newer AutoPilot builds have no MarineSamraj routine and never send the bank.

## Downloading approved entries

| Route | Response `200` |
| --- | --- |
| `GET /api/qa/banks` | `{ "banks": [{ "bank": "smy", "revision": 1042, "entryCount": 812 }] }` |
| `GET /api/qa/banks/:bank/entries?after=<revision>&limit=<n>` | `{ "entries": [Entry], "nextAfter": 1042, "hasMore": false }` |

- Any signed-in account may download.
- `after` defaults to `0`; `limit` defaults to 500, at most 1000. Entries come in ascending `revision` order;
  call again with `after = nextAfter` while `hasMore` is `true`.
- An unknown bank returns `404`.
- AutoPilot stores downloaded entries in that routine's local database with `source = 'amc'` and their
  `revision`, and uses them with exact matches only, never fuzzy.
- `GET /api/qa/banks`'s `entryCount` (approved entries) is what AutoPilot shows in its first-download dialog.

## Submitting learned answers

`POST /api/qa/banks/:bank/submissions`, any signed-in account, at most 100 submissions per request:

```json
{
    "submissions": [
        {
            "clientId": "6f1d2a7e-…",
            "bankName": "sagarmeinyog-v1",
            "module": "Module 3",
            "question": "What is the minimum …?",
            "questionKey": "8c9fb984…",
            "options": [
                { "position": 1, "text": "Two" },
                { "position": 2, "text": "Three" }
            ],
            "answer": { "text": "Three", "answerKey": "three" },
            "learnedAt": "2026-11-28T08:55:10.000Z",
            "reviewedAt": "2026-11-28T08:56:00.000Z",
            "origin": { "kind": "quiz", "name": "Module 3 quiz" }
        }
    ]
}
```

Response `200`, one result per submission in the same order:

```json
{ "results": [{ "clientId": "6f1d2a7e-…", "status": "pending" }] }
```

| `status` | Meaning | What AutoPilot does |
| --- | --- | --- |
| `accepted` | A new question that disagrees with nothing: added to AMC, for every app ([below](#accepting-new-answers)) | Marks it sent; the same sync downloads it |
| `pending` | Stored for review | Marks it sent; keeps using its own local answer |
| `duplicate` | This account already sent this `clientId` | Marks it sent (retries are safe) |
| `already_known` | The same answer is already approved | Marks it sent |
| `conflict` | An approved entry has a different answer; stored for review with the conflict shown | Marks it sent |

- `clientId` is a UUID the app creates once per learned answer and keeps; it makes retries idempotent.
- Limits per field: `bankName` 200 characters, `module` 200, `question` 4,000, each option and answer 1,000, at most
  12 options; `questionKey` is 64 lowercase hex characters and `answerKey` 1 to 1,000 characters. Anything else returns `400` for the whole
  request.
- `origin` (added 5 December 2026, owner request) says where the app learned the answer, so a reviewer can weigh it:
  `{ "kind", "name" }`. `kind` is `quiz` (a chapter quiz's feedback), `assessment` (corrected in an assessment's
  review after a fail), `phone` (answered from a phone during an assessment) or `browser` (picked in the browser and
  saved); `name` is the quiz or assessment, 1 to 200 characters. Optional: null or absent from an older app, which AMC
  shows as not recorded. Any other value returns `400` for the whole request.
- `already_known` and `conflict` compare `answerKey` with the approved entry's answers for the same identity.
- Only answers the user confirmed in AutoPilot (saved with "Save and continue" or reviewed after an attempt) are
  submitted. AutoPilot never submits a guess.

- **When it is sent:** about 10 seconds after the answer is saved, at sign-in and app start, and at every sync (at
  least every 15 minutes while signed in). Offline or signed out it waits on the computer and goes with the next sync.

## Accepting new answers

Owner decision, 2 December 2026. AMC checks each new submission against its whole database, in the same transaction
that stores it, and adds it as an approved entry (`source` `learned`, `authoritative` `false`, a new `revision`, so
every app downloads it) when all of these hold:

- AMC has no entry for that question (same bank, `bankName`, `module` and `questionKey`), not even a retired one.
- No approved entry anywhere with the same `questionKey` has other answers.
- No other answer for the question is waiting for review, this answer was not rejected before, and nobody decided the
  question from the copies.
- It holds together: two or more different options, the answer is one of them, and both keys are the ones the text
  rules give.

Otherwise it is `conflict` or `pending`, and only the admin or a reviewer adds it. The admin and the reviewers see what
was added in Q&A review, **Added automatically** (`status=auto_accepted`), with who sent it, and can correct or retire
it like any entry. The change history records `auto_accept` with no actor. An older app that doesn't know `accepted`
sends the answer once more, is answered `duplicate` and marks it sent.

## Reviewing submissions (AMC website)

The admin or an AutoPilot reviewer ([06_QA_COPIES_AND_REVIEW_API.md](06_QA_COPIES_AND_REVIEW_API.md#the-reviewer-permission)),
checked on the server for every request.

| Route | Purpose |
| --- | --- |
| `GET /api/qa/submissions?status=pending&bank=&page=&pageSize=` | Paginated list; `pageSize` at most 50. `status`: `pending`, `conflict`, `approved`, `auto_accepted` (added automatically, newest first), `rejected` or `already_known` |
| `POST /api/qa/submissions/:id/approve` | Approves: creates the entry or adds the answer; bumps the revision |
| `POST /api/qa/submissions/:id/reject` | `{ "reason"?: string }` (up to 500 characters) |
| `POST /api/qa/entries/:id/retire` | Withdraws an approved entry; bumps the revision |

The list response:

```json
{
    "submissions": [
        {
            "id": "s_51…",
            "status": "pending",
            "bank": "smy",
            "bankName": "sagarmeinyog-v1",
            "module": "Module 3",
            "question": "What is the minimum …?",
            "options": [{ "position": 1, "text": "Two" }, { "position": 2, "text": "Three" }],
            "answer": { "text": "Three", "answerKey": "three" },
            "submitterName": "Jagdeep",
            "learnedAt": "2026-11-28T08:55:10.000Z",
            "submittedAt": "2026-11-28T09:01:00.000Z",
            "appVersion": "1.1.0+build.165.ga542753",
            "rejectionReason": null,
            "autoAccepted": false,
            "entryId": null,
            "origin": { "kind": "assessment", "name": "Module 3 assessment" },
            "conflict": {
                "entryId": "e_8f2c…",
                "approvedAnswers": [
                    {
                        "text": "Two",
                        "answerKey": "two",
                        "source": "learned",
                        "origin": { "kind": "quiz", "name": "Module 3 quiz" },
                        "submitterName": "Jagdeep",
                        "addedAt": "2026-11-27T10:12:00.000Z"
                    }
                ]
            }
        }
    ],
    "page": 1,
    "pageSize": 20,
    "total": 1
}
```

`entryId` is the approved entry for the question, or `null`. `origin` is as the app sent it, or `null` (an older app).
`conflict` is `null` unless an approved entry with the same identity has different answers. Each of its
`approvedAnswers` says where AMC's answer came from (added 5 December 2026): `source` is `bundled` (AutoPilot's audited
sources), `learned` (approved from a submission) or `admin` (chosen by the admin or a reviewer); for `learned`,
`origin`, `submitterName` and `addedAt` are the submission's that taught it (each `null` when unknown), otherwise
`origin` and `submitterName` are `null` and `addedAt` is when the answer was added. Approve, reject and retire
return `200` with the updated submission (or `{ "entry": { "id", "status", "revision" } }` for retire). A list item
never shows the submitter's email or tokens.

## Correcting the database (admin)

The admin or an AutoPilot reviewer (the admin wins: [06](06_QA_COPIES_AND_REVIEW_API.md#deciding)). Admins browse every bank on the AMC website, find problems and correct entries in place. A correction is an ordinary
entry change: it gets a new `revision`, so every app picks it up on its next sync.

| Route | Purpose |
| --- | --- |
| `GET /api/qa/entries?bank=&q=&problem=&status=&page=&pageSize=` | Search entries (question text contains `q`, case-insensitive); `pageSize` at most 50 |
| `GET /api/qa/entries/:id` | One entry with its problems and its change history |
| `PATCH /api/qa/entries/:id` | `{ "answerPositions": [2], "note"?: string }`: the correct answers, by option position; at least one, each an existing option |
| `POST /api/qa/entries/:id/retire` · `POST /api/qa/entries/:id/restore` | Withdraw an entry, or bring it back |
| `GET /api/qa/problems?bank=&kind=&page=&pageSize=` | Entries with problems, newest first, with counts per kind |

Problem kinds, computed by AMC with the text rules above:

| `kind` | Meaning |
| --- | --- |
| `no_answer` | The entry has no answer |
| `answer_not_in_options` | An answer's `answerKey` is not `normalizedOption` of any option |
| `duplicate_options` | Two options have the same `normalizedOption` |
| `conflicting_answers` | Another entry with the same `questionKey` (in another bank name, module or bank) has a different set of answers |
| `pending_conflict` | A pending submission disagrees with this entry's approved answers |

- A correction stores each answer as the chosen option's `text` (with `optionText` applied) and `answerKey =
  normalize(that text)`, records who changed what and when (with the note), and marks the entry **authoritative**:
  `"authoritative": true` in `Entry`. Retire and restore are recorded the same way.
- **AMC is the source of truth for every entry** (owner decision, 28 November 2026). When AutoPilot applies any
  approved entry, its answers replace every local answer for that `(bankName, module, questionKey)`, whatever their
  source (from an earlier bundled file, learned or earlier AMC rows), and nothing local brings it back. Local
  answers are used only for questions AMC does not have yet, and the confirmed ones are submitted for review.
  `authoritative` now only records that an admin corrected the entry (shown on the website); the app treats every
  approved entry the same way.
- Approving a submission also makes the entry authoritative.
- **Disagreeing with AMC.** If a user confirms an answer that differs from an approved entry, the app uses it on
  that computer and submits it; AMC answers `conflict` and the admin sees both answers in Q&A review. Until the
  admin decides, that computer keeps the user's answer for that entry's current revision. **Rejecting** a conflict
  gives the entry a new revision (its answers unchanged), so the next sync puts AMC's answer back on that computer;
  **approving** adds the answer (or the admin corrects the entry on the Q&A database page), which also gives a new
  revision. Automatic saves never do this: only answers the user confirmed.

## Downloading the databases (admin)

The admin can download the approved entries as AutoPilot routine databases (owner decision, 1 December 2026), on the
AMC website's Q&A database page. Anyone else gets
`403`; reviewers do not get them.

| Route | Response `200` |
| --- | --- |
| `GET /api/admin/qa/databases/:bank` | `<bank>.db`, `Content-Type: application/vnd.sqlite3` |
| `GET /api/admin/qa/databases` | `amc-qa-databases-<YYYY-MM-DD>.zip`, `Content-Type: application/zip`: one `<bank>.db` per bank |

- An unknown bank returns `404`. A bank with no approved entries still gets a file, with no questions.
- Each file has AutoPilot's current layout (schema version 5, `PRAGMA user_version = 5`, `metadata.format =
  autopilot-routine-qa.v1`) and is built from the approved entries at the moment of the request. Retired entries are
  left out. Every answer is stored as a bundled one (`source = 'source'`), and `sync_state` and `qa_authoritative`
  are empty, so `npm run qa:import` reads the file back unchanged.
- `metadata` also holds `bank`, `amc_revision` (the bank's highest revision) and `exported_at` (ISO 8601).
- The files are a snapshot for the admin, not a sync: AutoPilot never downloads them, and the sync above stays the
  only way apps receive entries.

## Seeding the server

`npm run qa:import -- --bank <key> --file <path to the AutoPilot .db>` (AMC backend, admin machine only) imports a
bundled AutoPilot database as approved `bundled` entries. It is idempotent: an entry that already exists keeps its
revision unless its options or answers changed. It reads `qa_questions` (`id`, `bank_name`, `module`, `question_text`,
`question_key`), `qa_options` (`question_id`, `position`, `option_text`) and the `qa_answers` rows (`question_id`,
`answer_text`, `answer_key`) whose `source` is `'source'`; learned answers in a file are never imported. Entries an admin has corrected (`authoritative`) are
never changed by an import, so a re-import cannot bring back a corrected bundled answer.

## Errors

Errors are `{ "error": "<sentence a person can read>" }`, never a stack trace or SQL.

| Status | When |
| --- | --- |
| `400` | Malformed body or query (unknown fields rejected) |
| `401` | Missing, expired or revoked token; AutoPilot refreshes once, then asks the user to sign in again |
| `403` | Signed in but not allowed (review routes for non-admins) |
| `404` | Unknown bank, submission or entry |
| `409` | Approving a submission that is no longer pending |
| `429` | Rate limited; AutoPilot waits for `Retry-After` |
| `5xx` | Server trouble; AutoPilot retries later with back-off and keeps working offline |

## Rules both sides follow

- **Opt-in and offline-first.** AutoPilot works fully without AMC; sync failures never pause a course routine.
- **Never guess.** AMC serves only approved answers, each one confirmed by a person; AutoPilot still pauses on any question it cannot
  match exactly.
- **Least data.** Submissions carry the question, options, chosen answer, module, times, app version and where the
  answer was learned (the quiz or assessment's name). No page
  addresses, course-site accounts, screenshots or other page text.
- **SQLite only, no JSON** (owner decision, 29 November 2026). AutoPilot reads and writes Q&A only in its SQLite
  files (`~/.autopilot/databases/qa/<bank>.db`). It never creates, reads or imports a JSON answer bank, and a new
  installation has no `answer-banks` folder.
- **No Q&A ships with the app** (owner decision, 29 November 2026). A new installation creates each file empty, in the
  current schema, and fills it from `GET /api/qa/banks/:bank/entries` from `after=0` with `limit=1000`, after the user
  agrees in the dialog that follows the first AMC sign-in. Course routines refuse to start until their bank's file
  is complete. An installation updated from an earlier version keeps its files (marked `bundled-legacy`) and syncs as
  before. AMC stores Q&A only in PostgreSQL; JSON is
  only the wire format of this API.
- **Contract changes** are made here first, then in AMC (routes, validation, tests) and AutoPilot (client,
  tests) in the same piece of work.
