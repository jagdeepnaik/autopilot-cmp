# Shared documents

> **Generated copy, do not edit.** The source is the AMC hub: `~/Projects/Agents/AmcHub/docs/shared/00_INDEX.md`. Edit it there; `tools/sync_shared_docs.py` regenerates this file.

**Type:** reference · **Checked:** 2026-12-29

## Overview

The agreements between AMC and its apps: what each side sends and may do. Pick the page by subject in the table.

## Technical

Written only in the AMC hub (`~/Projects/Agents/AmcHub/docs/shared/`) and copied
read-only into AMC (`private/handbook/shared/`), and AutoPilot (`private/docs/shared/`).

| Document | Purpose | Last checked |
| --- | --- | --- |
| [01_QA_SYNC_API.md](01_QA_SYNC_API.md) | How AutoPilot apps sign in to AMC and sync the routine Q&A banks; which learned answers AMC adds by itself | 2 December 2026 |
| [02_DIAGNOSTICS_AND_DOWNLOADS_API.md](02_DIAGNOSTICS_AND_DOWNLOADS_API.md) | Routine run logs (local files, upload, admin viewer) and publishing AutoPilot installers to AMC downloads | 24 December 2026 |
| [03_ACCOUNTS_AND_MACHINES_API.md](03_ACCOUNTS_AND_MACHINES_API.md) | One script-created admin; admin-created accounts with machine limits; app machine enrolment and approval (one app per machine record); linking the browser through the app | 24 December 2026 |
| [04_SIGN_IN_AND_SESSIONS.md](04_SIGN_IN_AND_SESSIONS.md) | Signing in and out for every user and platform (website, AutoPilot desktop, Android, Open AMC), in plain words, then the technical detail: website and app sessions, tokens, machine IDs, secure storage, reset codes, logging, tables, limits and error codes | 29 November 2026 |
| [06_QA_COPIES_AND_REVIEW_API.md](06_QA_COPIES_AND_REVIEW_API.md) | Each app's Q&A differences as its account's copy, the AutoPilot reviewer permission (up to three accounts), comparing the copies and deciding the source of truth (the admin wins) | 1 December 2026 |
| [07_AUTOPILOT_API_V1.md](07_AUTOPILOT_API_V1.md) | AutoPilot's own namespace, `/api/apps/autopilot/v1`: its routes, only AutoPilot's sessions, the shared paths kept for older builds | 24 December 2026 |
| [08_SMY_PROGRESS_API.md](08_SMY_PROGRESS_API.md) | Each Sagar Mein Yog profile's progress per module, sent by AutoPilot and combined on AMC for the admin and the AutoPilot reviewers | 1 December 2026 |
| [09_LIVE_ASSESSMENT_API.md](09_LIVE_ASSESSMENT_API.md) | Watching a running SMY assessment live and answering its unknown questions from the phones of the account that owns the computer | 2 December 2026 |
| [10_SEAQ_STUDIO_DOWNLOADS_API.md](10_SEAQ_STUDIO_DOWNLOADS_API.md) | Publishing SeaQ Studio Audio (Android and Windows) through AMC's downloads: downloads for every signed-in account, its release folder, the admin's delete, and its public update check and latest files under `/api/apps/seaqstudio/v1` | 29 December 2026 |
| [11_SEAQ_STUDIO_SIGN_IN_AND_MODELS_API.md](11_SEAQ_STUDIO_SIGN_IN_AND_MODELS_API.md) | SeaQ Studio Audio's sign-in with AMC accounts, its devices approved per app, its sessions, and the voice models it downloads (catalogue, resumable files, the admin's Models page) | 24 December 2026 |
| [12_SEAQ_STUDIO_VIDEO_API.md](12_SEAQ_STUDIO_VIDEO_API.md) | SeaQ Studio Video: sign-in on approved computers, voices, app updates, tools and shared library packs the admin approves, under `/api/apps/seaqstudiovideo/v1` (built on a practice server, not live) | 29 December 2026 |
