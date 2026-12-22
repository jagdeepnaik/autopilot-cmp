# 23 — Update a Versioned Answer Bank

**Type:** reference · **Layer:** autopilot · **Checked:** 2026-12-22

## Overview

This page explains how AutoPilot keeps its answers in versioned banks inside its database. It shows how a routine
chooses a bank and how developers update the reviewed answers on AMC. It also describes the answer format used for the
Sagar Mein Yog course.

## Technical

[All guides](../00_INDEX.md) · [Browser and alerts](22_BROWSER_AND_ALERT_SETTINGS.md)

## SQLite only

Q&A lives only in SQLite (owner decision, 29 November 2026). The app never creates, reads or imports a JSON answer
bank: a new installation has no `answer-banks` folder, and one left by an older version is neither read nor changed.

Each routine has one database. A bank is a plain name inside it, never a file name: lowercase letters, digits and
hyphens, ending in `-v<number>` (the [Q&A sync contract](../shared/01_QA_SYNC_API.md)'s bank names).

| Routine | Database | Banks |
| --- | --- | --- |
| Sagar Mein Yog | `smy.db` | `sagarmeinyog-v1` |
| OLP | `olp.db` | `oceantg-v1`, `olp-apk-01-v1` … `olp-apk-06-v1`, `olp-apk-multi-answer-reference-v1` |
| Seagull | `seagull.db` | `ces-qa-v1` |
| MarineSamraj | `marinesamraj.db` | `marinesamraj-public-v1` |
| DGS (reserved, no entries yet) | `smy.db` | `dgs-elearning-v1` |

Up to 1.8.1 the names were old file names (`sagarmeinyog-ver-1.0.json`, `ces_qa.db` and so on). 1.9.0 renames them in
place: every routine database (schema version 5, after a `<file>.before-v5.bak` copy) and every saved routine.

Active database folder:

- Mac/Linux: `~/.autopilot/databases/qa/`
- Windows: `%USERPROFILE%\.autopilot\databases\qa\`

**Open Q&A database folder** inside routine options (or **Settings → Routine files → Q&A database folder**) opens it.

No database ships with the app (owner decision, 29 November 2026). A new installation downloads them from AMC after
the first sign-in (**AMC sync (desktop sidebar) → Download Q&A databases**); until a routine's database is downloaded, its
course routines don't start. An installation updated from an earlier version keeps the databases it has.

## Choose a bank for a routine

1. In the routine options, open the **Q&A bank** list. It shows the bank names present in the routine's database.
2. Pick one, then **Check bank and reload list** to confirm it has questions.
3. **Save** the routine. The next run loads it; an active assessment keeps its current answer snapshot.

Approved corrections and learned answers are written to the chosen bank inside its routine database.

## Update the reviewed answers on AMC (developers)

The reviewed audit sources stay in `private/qa/` (JSON and CSV exports, for example
`private/qa/sagarmeinyog-ver-1.0.json`); they are read only by the build script, never by the app. After changing a
source record, run `python3 private/scripts/build_qa_database.py`. It rebuilds `private/qa/smy.db`, `olp.db`,
`seagull.db` and `marinesamraj.db` with plain bank names (a source named `<bank>-ver-<major>.<minor>.json` becomes
`<bank>-v<major>`); `QaImportSourceKeysTest` (`shared`) checks their keys. These files are not packaged: AMC imports
them as approved entries (`npm run qa:import -- --bank <key> --file <path>`, in the AMC project), and every app gets
the change with its next sync, without touching its learned answers.

## Sagar Mein Yog answer format

Options and answers are plain text, without choice numbers. The website may display numbered or shuffled choices;
the app compares full question text and the complete option set after removing display-order labels. Approved answers
are saved without those labels, keeping meaningful numbers such as `2.1 liters`.
