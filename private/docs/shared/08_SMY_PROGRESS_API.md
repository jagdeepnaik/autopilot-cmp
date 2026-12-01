# SMY progress sync API

> **Generated copy, do not edit.** The source is the Cosmos–AutoPilot hub: `~/Projects/Agents/CosmosAutoPilotHub/docs/shared/08_SMY_PROGRESS_API.md`. Edit it there; `tools/sync_shared_docs.py` regenerates this file.

AutoPilot sends each Sagar Mein Yog (SMY) profile's progress to Cosmos, and the admin and the AutoPilot reviewers see
every profile combined, from every account and computer, on the Cosmos website and in the Cosmos app (owner
decision, 1 December 2026). Only a summary per module leaves the computer.

## Contents

- [The rules](#the-rules)
- [Profiles and modules](#profiles-and-modules)
- [Sending progress (AutoPilot)](#sending-progress-autopilot)
- [Reading progress (admin and reviewers)](#reading-progress-admin-and-reviewers)
- [Errors](#errors)

## The rules

- **Opt-in, like the Q&A sync.** AutoPilot sends progress only while signed in to Cosmos, and queues it while offline.
  A failed send never pauses a routine.
- **A summary per module, nothing else.** Sent: the profile's name and AutoPilot's key for it, and for each module the
  videos done, the quizzes done, whether the assessment was passed and its best score, whether the certificate was
  saved, and when it was checked. Never sent: page text, attempt details, certificate files, time spent, the course
  site's sign-in or anything about other routines (DGS included).
- **Combined across accounts and computers.** A profile is one person on the SMY site, whoever runs the routine for
  them. Cosmos merges every send of the same `profileKey`; for each module the newest `checkedAt` wins.
- **Who sees it.** The admin and the AutoPilot reviewers
  ([06](06_QA_COPIES_AND_REVIEW_API.md#the-reviewer-permission)); anyone else gets `403`.
- **Storage.** Cosmos keeps only the SHA-256 of `profileKey` (lowercase hex) and the display name encrypted at rest, as
  account names are.

## Profiles and modules

- `profileKey`: AutoPilot's key for the profile, `sagarmeinyog:` followed by the normalised name (1 to 300
  characters). Opaque to Cosmos.
- The ten modules, in this order: Emotional Wellness, Economic Wellness, Physical Wellness, Occupational Wellness,
  Social Wellness, Environmental Wellness, Climatic Wellness, Intellectual Wellness, Cultural Wellness, Spiritual
  Wellness. Any other name is `400`.
- A module is **complete** when all its videos are done (`videosTotal > 0` and `videosCompleted >= videosTotal`) and
  its assessment is passed.
- A module's **progress** is half its videos (`videosCompleted / videosTotal`, at most 1; 0 when the total is 0) plus
  half its assessment (1 when passed). A profile's `progress` is the average over all ten modules (a module never sent
  counts 0), as a whole percentage, rounded.
- A profile's `status`: `finished` (ten complete modules), `not_started` (progress 0) or `in_progress`.

## Sending progress (AutoPilot)

`PUT /api/apps/autopilot/v1/smy/profiles`, an AutoPilot app session only
([07](07_AUTOPILOT_API_V1.md#the-rules)), at most 20 profiles per request:

```json
{
    "profiles": [
        {
            "profileKey": "sagarmeinyog:asha sailor",
            "displayName": "Asha Sailor",
            "checkedAt": "2026-12-01T09:12:00.000Z",
            "modules": [
                {
                    "module": "Emotional Wellness",
                    "videosCompleted": 4,
                    "videosTotal": 4,
                    "quizzesCompleted": 1,
                    "quizzesTotal": 2,
                    "assessmentPassed": true,
                    "assessmentBestScore": 90,
                    "certificateSaved": true
                }
            ]
        }
    ]
}
```

- `displayName` 1 to 200 characters; `checkedAt` ISO 8601, not more than 5 minutes in the future; `modules` 1 to 10,
  each module at most once; counts are whole numbers 0 to 500, a `…Completed` never above its `…Total`;
  `assessmentBestScore` 0 to 100 or `null`. Unknown fields are `400`.
- `200 { "saved": <profiles> }`. Sending the same progress again changes nothing. A module older than what Cosmos has
  is ignored; the display name follows the newest send.
- Cosmos records which account and computer sent each profile, and when.

## Reading progress (admin and reviewers)

| Route | Response `200` |
| --- | --- |
| `GET /api/smy/profiles?q=&status=&sort=&page=&pageSize=` | `{ "profiles": [ProfileSummary], "page", "pageSize", "total", "counts": { "all", "notStarted", "inProgress", "finished" } }` |
| `GET /api/smy/profiles/:id` | `{ "profile": ProfileDetail }`; `404` when unknown |

- `q`: part of the display name, case-insensitive. `status`: `not_started`, `in_progress` or `finished` (empty for all).
  `sort`: `progress` (lowest first, the default), `name` or `checked` (newest first). `pageSize` defaults to 20, at
  most 50. `counts` ignore `status` but follow `q`.

`ProfileSummary`:

```json
{
    "id": "smy_3f1c…",
    "displayName": "Asha Sailor",
    "status": "in_progress",
    "progress": 45,
    "modulesComplete": 3,
    "videosCompleted": 22,
    "videosTotal": 40,
    "assessmentsPassed": 4,
    "certificatesSaved": 3,
    "lastCheckedAt": "2026-12-01T09:12:00.000Z",
    "lastSyncedAt": "2026-12-01T09:12:05.000Z",
    "sources": [
        {
            "accountId": "a1b2…",
            "accountName": "Rita",
            "machineLabel": "AutoPilot on MacBook",
            "platform": "macos",
            "lastSyncedAt": "2026-12-01T09:12:05.000Z"
        }
    ]
}
```

`ProfileDetail` is a `ProfileSummary` plus `"modules"`: all ten modules in the order above, each `{ "module",
"videosCompleted", "videosTotal", "quizzesCompleted", "quizzesTotal", "assessmentPassed", "assessmentBestScore",
"certificateSaved", "complete", "progress", "checkedAt" }` (`progress` 0 to 100; a module never sent has zeros,
`false`, `null` score and `null` `checkedAt`).

- `sources` lists every account and computer that sent the profile, newest first. A deleted account or computer is
  left out.

## Errors

As in the Q&A contract: `{ "error": "<sentence>", "code"?: "<CODE>" }`. `400` malformed body or query, `401` no or
expired token, `403` not the admin or a reviewer (reading) or not an AutoPilot session (sending, `WRONG_APP`), `404`
unknown profile, `429` rate limited.
