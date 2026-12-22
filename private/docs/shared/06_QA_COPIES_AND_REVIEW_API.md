# Q&A copies and review contract

> **Generated copy, do not edit.** The source is the AMC–AutoPilot hub: `~/Projects/Agents/AmcAutoPilotHub/docs/shared/06_QA_COPIES_AND_REVIEW_API.md`. Edit it there; `tools/sync_shared_docs.py` regenerates this file.

Last checked: 1 December 2026. Owner: AMC (the server owns the contract; AutoPilot adapts to it).

Every AutoPilot app keeps its own Q&A database and gains answers as it is used. Each app sends AMC the answers in
which it **differs** from AMC, as its account's **copy**. The admin and up to three **AutoPilot reviewers** compare
the copies and decide the right answer, which becomes AMC's approved entry (the source of truth); every app then
downloads it as usual ([01_QA_SYNC_API.md](01_QA_SYNC_API.md)). Owner decisions, 1 December 2026:

- A copy holds only the differences from AMC, never the whole database.
- Reviewers see counts only, never which accounts gave an answer.
- Only the admin and reviewers correct the source of truth. The admin turns the reviewer permission on for at most
  three accounts (and only the admin creates accounts). Where the admin and a reviewer disagree, the admin wins.
- Reviewers also approve and reject submissions.

On this page:

- [The reviewer permission](#the-reviewer-permission)
- [Sending a copy (AutoPilot)](#sending-a-copy-autopilot)
- [Comparing the copies](#comparing-the-copies)
- [Deciding](#deciding)
- [Errors](#errors)

## The reviewer permission

- `canReviewQa` on an account ([03_ACCOUNTS_AND_MACHINES_API.md](03_ACCOUNTS_AND_MACHINES_API.md#admin-routes-website-and-app)): in
  `Account`, and in `PATCH /api/admin/accounts/:id` and `POST /api/admin/accounts` bodies (`boolean`, optional, default
  `false`). Turning it on for a fourth account answers `409 { "code": "REVIEWER_LIMIT_REACHED" }`. The admin always has
  it and can't be given or refused it (`400`). A disabled account keeps the flag but can't sign in.
- `GET /api/auth/me` adds `"canReviewQa": boolean` (true for the admin).
- **Q&A review routes** ([01_QA_SYNC_API.md](01_QA_SYNC_API.md#reviewing-submissions-amc-website) and
  [correcting the database](01_QA_SYNC_API.md#correcting-the-database-admin)): `GET /api/qa/submissions`, `POST
  …/approve`, `POST …/reject`, `GET /api/qa/entries`, `GET /api/qa/entries/:id`, `PATCH /api/qa/entries/:id`, `POST
  …/retire`, `POST …/restore`, `GET /api/qa/problems`, and the routes on this page, accept the admin or a reviewer. The
  permission is read from the database on every request, so removing it takes effect at once. Anyone else gets `403`
  as before. Every other admin route stays admin only.
- Every change a reviewer makes is recorded with the reviewer as its actor, as for the admin.

## Sending a copy (AutoPilot)

`PUT /api/qa/banks/:bank/copy`, with an app token (`401` without one; a website token gets `403`).

```jsonc
{
  "copyId": "4b0c…",          // a UUID for this copy; the same for all its parts
  "part": 1,                  // 1 … parts
  "parts": 3,                 // 1 … 20
  "differences": [            // at most 500 a part, so at most 10,000 a copy; an empty copy (parts 1, []) clears it
    {
      "bankName": "sagarmeinyog-v1", "module": "Module 3",
      "question": "…", "questionKey": "<64 hex>",
      "options": [{ "position": 1, "text": "…" }],      // 0 … 12, as in submissions
      "answer": { "text": "…", "answerKey": "…" },
      "kind": "confirmed"     // "confirmed" (the user confirmed it), "learned" (seen right on a page), "automatic"
    }
  ]
}
```

- **A difference** is a question (bank, `bankName`, `module`, `questionKey`) for which the app's answer is not among
  AMC's approved answers, or for which AMC has no approved entry. One difference per question and answer key.
- **Retired banks.** A copy of a retired bank (`marinesamraj`, see the Q&A sync contract's "Retired banks") is accepted
  and dropped: `200 { "received": <part>, "complete": <part is the last> }`, nothing stored.
- **Replacing.** AMC keeps the parts of a copy until all `parts` arrived (an hour at most), then replaces the
  account's previous copy of that bank with it in one transaction. Answer `200 { "received": 1, "complete": false }`
  until the last part, then `{ "received": 3, "complete": true }`. A part sent twice is accepted once. Parts of
  another `copyId` for the same bank start over.
- **When.** The app sends a copy when its answers changed since the last complete copy, at most once an hour, and
  after a sync downloaded answers (which may remove differences). Limits as for submissions (text lengths,
  `qaSubmitLimiter`).
- **Kept.** Only each account's latest complete copy per bank. A copy not replaced for 180 days is deleted. Deleting
  an account deletes its copies.

## Comparing the copies

`GET /api/qa/copies?bank=&kind=&page=&pageSize=` (admin or reviewer). `kind`: `missing` (AMC has no approved entry),
`differs` (AMC has one, with other answers), or empty for both. `pageSize` at most 50, default 20. Most accounts
first, then most recent.

```jsonc
{
  "items": [{
    "bank": "smy", "bankName": "sagarmeinyog-v1", "module": "Module 3",
    "questionKey": "<64 hex>", "question": "…", "options": [{ "position": 1, "text": "…" }],
    "amc": { "entryId": "e_…", "answers": [{ "text": "…", "answerKey": "…" }] },   // null: no approved entry
    "answers": [{ "text": "…", "answerKey": "…", "accounts": 3, "confirmed": 2 }],   // counts only, most accounts first
    "accounts": 4,                      // accounts whose copy has this question
    "lastSeenAt": "2026-12-01T10:00:00.000Z",
    "decision": { "by": "admin", "answerKey": "…", "decidedAt": "…" }   // or "reviewer", or null
  }],
  "page": 1, "pageSize": 20, "total": 37
}
```

Only answers that still differ from AMC's current approved answers are listed, so a decided question leaves the
list until a later copy disagrees again. Account names, emails and computers are never included.

## Deciding

`POST /api/qa/copies/decide` (admin or reviewer):

```jsonc
{ "bank": "smy", "bankName": "sagarmeinyog-v1", "module": "Module 3", "questionKey": "<64 hex>",
  "answerKey": "…",          // one of the listed answers; or null to keep AMC's answer
  "note": "…" }              // optional, at most 500 characters
```

- **An answer chosen:** AMC's approved entry for the question gets exactly that answer (an existing entry is
  corrected; otherwise one is created from a copy's question, options and answer). The entry's bank revision rises, so
  every app downloads it. The change history records `correct` or `approve`, the actor and the note.
- **`answerKey: null`:** AMC's entry stays as it is (`409 { "code": "NO_ENTRY" }` when there is none). The decision is
  recorded, and copies that still differ stay listed with the decision shown.
- **Admin wins.** A question the admin decided can be decided again only by the admin: a reviewer gets
  `403 { "code": "DECIDED_BY_ADMIN" }`, here and when correcting, retiring or restoring that question's entry. The admin
  may change a reviewer's decision at any time.
- Answer: `200 { "entry": Entry | null, "decision": { "by", "answerKey", "decidedAt" } }`.

## Errors

| Status | When |
| --- | --- |
| `400` | Invalid body or query (as every route) |
| `401` | No token |
| `403` | Not the admin or a reviewer; a website token sending a copy; `DECIDED_BY_ADMIN` |
| `404` | Unknown bank; no copy answer with that `answerKey` for the question |
| `409` | `REVIEWER_LIMIT_REACHED`; `NO_ENTRY` |
| `429` | Rate limited |
