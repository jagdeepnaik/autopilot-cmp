# AutoPilot Project Guides

[All documentation](../00_INDEX.md) · [Common guides](../common/00_INDEX.md)

AutoPilot-specific commands, machine workflows, routine behavior and recorded evidence. Project guide numbers begin at 20. General setup and tutorials live in common/.

<!-- docs-index:begin -->
| No. | Guide | What it covers |
|---|---|---|
| 20 | [One Command: Sync, Build, Install and Debug on Every Desktop Machine](20_ONE_COMMAND_BUILDS.md) | This guide explains how to sync, build, install and debug AutoPilot on every desktop machine with one command. |
| 21 | [Build AutoPilot for Windows on Legion](21_BUILD_WINDOWS_ON_LEGION.md) | This guide shows how to build AutoPilot for Windows on the Legion computer. |
| 22 | [Check the Chrome Extension and Alert Sounds](22_BROWSER_AND_ALERT_SETTINGS.md) | This page shows how to check the Chrome extension after an app update and how to test the alert sounds. |
| 23 | [Update a Versioned Answer Bank](23_UPDATE_ANSWER_BANK.md) | This page explains how AutoPilot keeps its answers in versioned banks inside its database. |
| 24 | [Resume Saved Sagar Mein Yog Progress](24_SAVED_COURSE_PROGRESS.md) | This page explains how AutoPilot saves and resumes Sagar Mein Yog course progress. |
| 25 | [Fetch AutoPilot Build Artifacts](25_COPY_WINDOWS_INSTALLER.md) | This page is a short pointer to where the build-artifact fetch instructions now live. |
| 26 | [Build AutoPilot for Linux on the Home Server](26_BUILD_LINUX_ON_SERVER.md) | This guide shows how to build the AutoPilot DEB installer on the Debian home server. |
| 27 | [Copy AutoPilot Installers from the Home Server](27_COPY_SERVER_INSTALLERS.md) | This guide shows how to copy the AutoPilot installers from the home server to the Mac. |
| 28 | [Start, Stop, Test and Monitor the Server's Windows VM](28_START_STOP_WINDOWS_BUILD_VM.md) | This guide explains how to start, stop, test and monitor the Windows virtual machine on the home server. |
| 29 | [Build AutoPilot in the Server Windows VM](29_BUILD_WINDOWS_IN_SERVER_VM.md) | This guide shows how to build AutoPilot inside the Windows virtual machine on the home server. |
| 30 | [How AutoPilot works](30_HOW_AUTOPILOT_WORKS.md) | This document explains how AutoPilot works, from launch to the last click. |
| 31 | [Windows installer failure — Legion diagnosis](31_WINDOWS_INSTALLER_DIAGNOSIS.md) | This page is a historical record of why the Windows installer failed on the Legion computer. |
| 32 | [AutoPilot Windows Build and Debug Reference](32_WINDOWS_BUILD_DEBUG_REFERENCE.md) | This page keeps the recorded evidence for building and debugging AutoPilot on Windows. |
| 33 | [AutoPilot Server Build Tests and Recorded Results](33_SERVER_BUILD_TESTS_AND_RESULTS.md) | This page records the results of the server build tests for AutoPilot. |
| 34 | [Clone AutoPilot on Legion for the First Time](34_CLONE_AUTOPILOT_ON_LEGION.md) | This page shows how to clone AutoPilot onto the Legion Windows computer for the first time. |
| 35 | [Set Up the AutoPilot Windows Debug Launcher](35_SET_UP_WINDOWS_DEBUG_LAUNCHER.md) | This page explains how the AutoPilot Windows debug launcher was set up. |
| 36 | [AutoPilot Windows Tasks — Quick Links](36_WINDOWS_TASKS_QUICK_LINKS.md) | This page is a short list of quick links to the Windows task guides for AutoPilot. |
| 37 | [AutoPilot Initial Setup — Quick Links](37_INITIAL_SETUP_QUICK_LINKS.md) | This page is a short list of quick links for AutoPilot's initial setup on Legion. |
| 38 | [AutoPilot Build Tasks — Quick Links](38_BUILD_TASKS_QUICK_LINKS.md) | This page is a short list of quick links for AutoPilot build tasks. |
| 39 | [Home Server Setup — Quick Links](39_SERVER_SETUP_QUICK_LINKS.md) | This page is a short list of quick links for setting up and using the home server. |
| 40 | [How the Chrome Extension Works](40_CHROME_EXTENSION_ARCHITECTURE.md) | This page explains how AutoPilot controls Chrome through its extension. |
| 41 | [Android APK Resource and SQLCipher Database Extraction](41_SEAGULL_ASSISTANT_APK_EXTRACTION_TUTORIAL.md) | This page is a step-by-step tutorial for unpacking an Android app file, inspecting its resources, finding its encrypted database and exporting the data. |
| 42 | [Home Server SSH Access Restrictions](42_HOME_SERVER_SSH_ACCESS.md) | This page describes the rules for who may sign in to the home server over SSH. |
| 43 | [MarineSamraj Public Collection](43_MARINESAMRAJ_PUBLIC_COLLECTION.md) | This page describes the MarineSamraj public collection routine. |
| 44 | [The phone app: a monitor](44_PHONE_MONITOR.md) | This page explains the AutoPilot phone app, which monitors SMY progress and Q&A review. |
| 45 | [Plan: notifications, phone refresh and routines in several browsers](45_PLAN_MULTI_BROWSER_ROUTINES.md) | This page is a plan for running Sagar Mein Yog routines in several Chrome browsers at the same time, with notifications and phone refresh. |
<!-- docs-index:end -->

## Server SSH audit

[21 November 2026: key-only and Mac-only access checks](../../reports/2026-11-21-home-server-ssh-access-audit.md).
The initial audit found password access enabled. The follow-up records dedicated-key hardening,
source restrictions, positive/negative connection tests and remaining device-policy checks.

Last organization review: 21 November 2026. Dated results describe their original test sessions; they do not establish current machine availability.
