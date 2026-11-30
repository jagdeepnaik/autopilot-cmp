# Server health contract

> **Generated copy, do not edit.** The source is the Cosmos–AutoPilot hub: `~/Projects/Agents/CosmosAutoPilotHub/docs/shared/05_SERVER_HEALTH_API.md`. Edit it there; `tools/sync_shared_docs.py` regenerates this file.

Last checked: 30 November 2026. Owner: Cosmos (the server owns the contract; the Cosmos app adapts to it).

The admin sees the live health of the whole home server (the machine, every container of every site, the websites
from outside, the backups) on the Cosmos website and in the Cosmos app, and gets an email when something goes wrong
(owner decision, 30 November 2026). Nobody else sees any of it.

On this page:

- [How it works](#how-it-works)
- [The collector](#the-collector)
- [Routes](#routes)
- [Health](#health)
- [History](#history)
- [Alerts](#alerts)
- [Errors](#errors)

## How it works

```text
collector on the server (systemd, as the owner; every 10 s) ──writes──> /srv/sites/cosmos/health/
                                                                        ├── snapshot.json   (now)
                                                                        └── history.json    (24 h, one point a minute)
Cosmos backend (mounted read-only at /app/health) ──reads──> GET /api/admin/server-health… ──> website, Cosmos app
                                  └── every minute: alerts → server_alerts table → email to the admin
```

- Cosmos only **reads** the two files. It has no Docker socket and runs no command on the server, so a fault in
  Cosmos can't control the server.
- The collector reads only what it needs: `/proc`, `/sys` sensors, disk sizes, `docker inspect` fields named below and
  `docker stats`. It never reads a container's command, environment, mounts or logs, and never writes outside the
  health folder.

## The collector

`scripts/server/health_collect.py` in Cosmos (Python 3, standard library only), run by
`cosmos-health@<user>.service` (`Restart=always`, low priority). Every 10 seconds it writes `snapshot.json`; once a
minute it adds a point to `history.json` (at most 1,440 points, the oldest dropped). Both files are written to a
temporary name and renamed, so a reader never sees half a file. The websites are checked once a minute and their
certificates every 6 hours.

- **Websites** are the `http://<name> {` blocks of the server's Caddyfile (`--caddyfile`), checked as
  `https://<name>/`, plus any extra addresses, one per line, in the health folder's `sites.extra` (not in Git). No
  address is written in Git.
- **Groups** come from each container's `com.docker.compose.project` label; a container without one is in `other`.
- **Backups** are the newest file under each folder of `/srv/backups/` (`--backups`).

## Routes

All admin only (role read from the database), from the website or the Cosmos app; any other account gets the ordinary
`404 { "error": "Not found" }`, so it never learns the routes exist. Rate-limited like the other admin reads.

| Route | Answer |
| --- | --- |
| `GET /api/admin/server-health` | `{ "health": Health }` |
| `GET /api/admin/server-health/history?hours=24` | `{ "history": History }`; `hours` 1 to 24, default 24 |
| `GET /api/admin/server-health/settings` | `{ "settings": { "emailAlerts": boolean, "updatedAt": string \| null } }` |
| `PUT /api/admin/server-health/settings` | `{ "emailAlerts": boolean }` → the same as GET |

Clients refresh `server-health` every 10 seconds while the screen is open (never in the background) and `history`
every minute.

## Health

```jsonc
{
  "collectedAt": "2026-11-30T12:00:00.000Z",
  "ageSeconds": 4,                // seconds since collectedAt, when Cosmos answered
  "stale": false,                 // true when ageSeconds > 60: the collector has stopped
  "status": "ok",                 // "ok", "warning" or "critical": the worst open alert ("critical" when stale)
  "machine": {
    "uptimeSeconds": 92000,
    "cpu": { "cores": 12, "usagePercent": 3.2, "load1": 0.05, "load5": 0.09, "load15": 0.04 },
    "memory": { "totalBytes": 0, "availableBytes": 0, "usedBytes": 0, "swapTotalBytes": 0, "swapUsedBytes": 0 },
    "temperatures": [{ "name": "CPU", "celsius": 48 }, { "name": "NVMe disk", "celsius": 39 }],
    "disks": [{ "name": "system", "mount": "/", "totalBytes": 0, "usedBytes": 0, "freeBytes": 0 },
              { "name": "data", "mount": "/srv", "totalBytes": 0, "usedBytes": 0, "freeBytes": 0 }],
    "network": { "receiveBytesPerSecond": 0, "sendBytesPerSecond": 0 }
  },
  "groups": [{
    "name": "cosmos", "label": "Cosmos",
    "containers": [{
      "name": "cosmos-app", "service": "app", "image": "cosmos-app",
      "state": "running",         // Docker's: created, running, paused, restarting, exited, dead
      "health": "healthy",        // "healthy", "unhealthy", "starting" or null (no health check)
      "startedAt": "2026-11-30T11:00:00.000Z",
      "restarts": 0, "exitCode": 0,
      "cpuPercent": 0.4,          // of one core, as `docker stats` gives it; null when not running
      "memoryBytes": 120000000, "memoryLimitBytes": 536870912   // null when not running
    }]
  }],
  "sites": [{ "name": "cosmos", "url": "https://<name>/", "up": true, "statusCode": 200, "responseMs": 180,
              "checkedAt": "…", "certificateExpiresAt": "…" }],   // up: answered below 500 within 10 s
  "backups": [{ "name": "cosmos", "lastAt": "…", "ageHours": 9.5 }],
  "services": [{ "name": "docker", "active": true }, { "name": "fail2ban", "active": true }],
  "alerts": [Alert]
}
```

Labels: `cosmos` Cosmos, `seaq` SeaQ, `smartify` Smartify, `homeassistant` Home Assistant, `cloudflared` Edge (Caddy
and Cloudflare tunnel), `uptime` Uptime Kuma, `other` Other; any other name as it is. Groups are in that order, the
containers by name. Numbers the collector couldn't read are `null`; lists may be empty.

## History

```jsonc
{ "intervalSeconds": 60,
  "points": [{ "at": "…", "cpuPercent": 3.1, "memoryUsedPercent": 26.4, "load1": 0.1, "temperatureC": 47,
               "receiveBytesPerSecond": 1200, "sendBytesPerSecond": 900,
               "disks": { "system": 50.2, "data": 6.1 } }] }   // oldest first; per cent used for disks
```

## Alerts

`Alert`: `{ "key", "severity": "warning" | "critical", "title", "detail", "since" }`. Cosmos works them out from the
snapshot; `since` is when it first saw the alert (kept in `server_alerts`).

| Key | Warning | Critical |
| --- | --- | --- |
| `collector` | | No snapshot for more than 60 s |
| `disk:<name>` | Used above 85 % | Above 95 % |
| `memory` | Available below 10 % | Below 5 % |
| `cpu` | Above 90 % for the last 5 minutes (history) | |
| `temperature` | Any sensor above 85 °C | Above 95 °C |
| `container:<name>` | Unhealthy, or restarting | Exited with a non-zero code, or dead |
| `site:<name>` | Slower than 3 s | Down |
| `certificate:<name>` | Expires within 14 days | Within 3 days |
| `backup:<name>` | Newest file older than 26 hours | Older than 3 days |
| `service:<name>` | | `docker` or `fail2ban` not active |

- **Email:** with `emailAlerts` on (the default), Cosmos emails the admin when an alert has been open for two checks
  in a row (two minutes, so a blip sends nothing), and again when it closes. At most one email a minute, listing every
  change; nothing is sent while email isn't configured.
- Containers that exited with code 0 (one-off jobs) and containers without a compose project that aren't running raise
  no alert.

## Errors

- `503 { "error": "The server's health collector hasn't written anything yet.", "code": "SERVER_HEALTH_UNAVAILABLE" }`
  when there is no readable snapshot (development, or the collector was never installed). A snapshot that is only old
  is answered normally with `stale: true`.
- `400` for a bad `hours` or settings body, as for every admin route.
