# 07 — Debug a Windows JVM Application from the Mac

**Type:** how-to · **Layer:** common · **Checked:** 2026-12-22

## Overview

This guide shows how to debug a Windows Java application from the Mac. It is a reusable procedure with worked AutoPilot
examples, so adapt the names and paths for another project. You start the app so that it waits for the debugger, open a
tunnel from the Mac and then attach. Only the chosen app is debugged, and other Java programs are left running.

## Technical

Reusable procedure with worked AutoPilot examples. App names, SSH aliases, paths, script hooks and recorded results below are specific examples; adapt them to the destination project. Current AutoPilot commands and machine details are maintained in the [project guides](../autopilot/00_INDEX.md).

[All guides](../00_INDEX.md) · [One-time launcher setup](../autopilot/35_SET_UP_WINDOWS_DEBUG_LAUNCHER.md)

## PART F — REMOTE DEBUGGING — selected app only

This section debugs **AutoPilot**. Keep other Java apps running normally; do not kill all Java processes.

### F1. Launch AutoPilot with the debugger waiting

Sign into the Legion desktop. In **Windows SSH PowerShell**:

```powershell
Start-ScheduledTask -TaskName 'AutoPilot-Debug'
```

This uses the configured interactive launcher on the signed-in desktop. If the task is missing, follow [initial debug launcher setup](../autopilot/35_SET_UP_WINDOWS_DEBUG_LAUNCHER.md#14-how-the-debug-launcher-was-created). If AutoPilot is already running or port 5005 is occupied, close the intended previous debug session first; do not launch duplicates.

### F2. Open the debugger tunnel

**Fresh Mac Terminal:**

```sh
ssh -N -o ExitOnForwardFailure=yes -L 127.0.0.1:5005:127.0.0.1:5005 home-legion
```

Leave this window open. No output is expected while the tunnel is active; it is not stuck. Do not expose port 5005 publicly.

### F3. Attach Android Studio

On the Mac, open `/Users/jagdeep/Projects/AndroidStudio/AutoPilot` at the same revision as Legion. Select **desktopApp [attach :5005]** and click **Debug**, then resume startup if paused. The checked-in configuration attaches to `127.0.0.1:5005` with AutoPilot's JVM source mapping.

Reproduce the issue on the Legion desktop and inspect breakpoints on the Mac. Pausing the JVM pauses AutoPilot's extension connection too. Debug execution does not run or validate the MSI installer.

## PART G — STOP OR DISCONNECT

- Close AutoPilot normally after stopping its routine.
- Resume/detach the debugger, then press Control-C in the Mac tunnel window.
- Type `exit` in an idle Windows SSH session. If PowerShell was opened inside Command Prompt, type `exit` again to return to the Mac.
- To cancel a foreground build, press Control-C once in that build window and wait for the prompt. Do not terminate unrelated Java processes.

These are manual instructions. Editing this guide does not start a connection, build, installation, or monitoring task.
