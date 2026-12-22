# 11 — Set up Legion access through the home server and Cloudflare

**Type:** how-to · **Layer:** common · **Checked:** 2026-12-22

## Overview

This guide shows how to reach the Legion laptop through the home server and Cloudflare when the Mac cannot connect
directly. The connection goes to the home server first, which then connects to Legion on the home network. It works only
when the home server is online and Cloudflare access is signed in. It is a reusable procedure with worked AutoPilot
examples.

## Technical

Reusable procedure with worked AutoPilot examples. App names, SSH aliases, paths, script hooks and recorded results below are specific examples; adapt them to the destination project. Current AutoPilot commands and machine details are maintained in the [project guides](../autopilot/00_INDEX.md).

Use this route when the Mac cannot reach Legion directly. SSH first reaches the home server
through Cloudflare, then the home server connects to Legion at `192.168.1.22` on the home LAN.

## How the route works

```text
Mac → Cloudflare SSH → home-server-remote → 192.168.1.22:22 → Legion
```

This works only when the home server is online, Cloudflare Access is authenticated, and the home
server can reach Legion over the LAN.

## One-time setup

The Mac SSH configuration contains these two aliases:

```sshconfig
Host home-server-remote
    HostName ssh.naikio.in
    User jagdeep
    ProxyCommand /opt/homebrew/bin/cloudflared access ssh --hostname %h
    IdentityFile ~/.ssh/id_ed25519_server
    IdentitiesOnly yes

Host home-legion-remote
    HostName 192.168.1.22
    User jagdeep
    ProxyJump home-server-remote
    IdentityFile ~/.ssh/id_ed25519_legion
    IdentitiesOnly yes
    ForwardAgent no
    StrictHostKeyChecking yes
    UserKnownHostsFile ~/.ssh/legion_known_hosts
    ServerAliveInterval 30
    ServerAliveCountMax 3
```

Check the resolved configuration:

```sh
ssh -G home-legion-remote | grep -E '^(hostname|user|port|proxyjump|identityfile) '
```

## Test in order

First test Cloudflare access to the home server:

```sh
ssh home-server-remote 'hostname; whoami'
```

Then test that the home server can see Legion's SSH port:

```sh
ssh home-server-remote 'nc -vz -w 5 192.168.1.22 22'
```

Finally test the complete route:

```sh
ssh home-legion-remote powershell -NoProfile -Command "hostname; whoami"
```

Expected output includes the Legion computer name and a user such as `desktop-v912bak\jagdeep`.

## Use the routed Legion connection

From the Mac Terminal, connect directly to an interactive PowerShell session:

```sh
ssh -tt home-legion-remote powershell -NoLogo -NoProfile
```

The prompt should be similar to:

```text
PS C:\Users\jagdeep>
```

Use `home-legion-remote` for this route. The existing `home-legion` alias is the direct-LAN
connection and does not use Cloudflare.

Open a normal remote shell:

```sh
ssh home-legion-remote
```

Run a Windows command:

```sh
ssh home-legion-remote powershell -NoProfile -Command "Get-ComputerInfo -Property WindowsProductName"
```

Copy a file to Legion:

```sh
scp ./file.txt home-legion-remote:'C:/Users/jagdeep/Downloads/file.txt'
```

The existing `home-legion` alias remains the direct-LAN route. Use `home-legion-remote` only
when direct access is unavailable. This route does not require a private key on the home server;
the Mac's key is used for the final Legion connection through SSH forwarding.

If the interactive session does not open, run these checks in order:

```sh
ssh home-server-remote 'hostname; whoami'
ssh home-legion-remote powershell -NoProfile -Command "hostname; whoami"
```

The first command confirms Cloudflare access to the home server. The second confirms the complete
home-server-to-Legion route without opening an interactive prompt.

## Troubleshooting

- `cloudflared` authentication errors: run `cloudflared access login https://ssh.naikio.in`, then
  repeat the Cloudflare test.
- The first connection may ask you to confirm the host key. Confirm only when the hostname and
  fingerprint match the machine you expect.
- `nc` reports connection refused or times out: Legion is offline, its IP changed, or Windows SSH
  is not running. Check Legion locally or through another available route.
- `Permission denied (publickey)`: confirm that the Mac has
  `~/.ssh/id_ed25519_legion` and that its public key is installed for `jagdeep` on Legion.
- To force the route without the alias:

```sh
ssh -J home-server-remote home-legion powershell -NoProfile -Command "hostname; whoami"
```

