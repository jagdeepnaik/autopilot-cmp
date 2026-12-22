# 34 — Clone AutoPilot on Legion for the First Time

**Type:** how-to · **Layer:** autopilot · **Checked:** 2026-12-22

## Overview

This page shows how to clone AutoPilot onto the Legion Windows computer for the first time. It is needed only once per app. On the configured Legion the checkout already exists, so the page tells you to skip it and never clone over an existing folder.

## Technical

[All guides](../00_INDEX.md) · [SSH setup](../common/04_SET_UP_WINDOWS_SSH.md) · [Build after cloning](21_BUILD_WINDOWS_ON_LEGION.md)

## PART B — NEW PROJECT PREPARATION — once per app

For AutoPilot, this means the first checkout only. **Skip this entire part on the configured Legion: the checkout already exists.** Never clone over an existing folder.

**Mac Terminal:**

```sh
ssh home-legion
```

If the connected prompt does not start with `PS`, enter:

```text
powershell.exe -NoProfile
```

**Windows SSH PowerShell — first clone only:**

```powershell
$ErrorActionPreference = 'Stop'
if (Test-Path 'C:\Users\jagdeep\Projects\AutoPilot') { throw 'AutoPilot already exists. Stop and use Part C.' }
New-Item -ItemType Directory -Force 'C:\Users\jagdeep\Projects' | Out-Null
git clone https://github.com/amcnaik/autopilot-cmp.git C:\Users\jagdeep\Projects\AutoPilot
if ($LASTEXITCODE -ne 0) { throw 'Clone failed. Stop here.' }
```

Continue with [C2: open AutoPilot](21_BUILD_WINDOWS_ON_LEGION.md#c2-open-autopilot) in the same window.
