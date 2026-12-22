#!/usr/bin/env python3
"""Pins the Android component names: the manifest's classes keep the fully qualified names already shipped.

A component name is stored on people's phones (the enabled accessibility service, scheduled jobs, home shortcuts,
pending intents), so renaming a code package must never rename it. The pinned list is
private/scripts/android_components.json (name -> kind). This check fails when
- a component in androidApp's manifest is not in the list, or a listed one is missing from the manifest, or
- a pinned class is not declared in a Kotlin file of that package.

Run from anywhere; standard library only. `./dev check` runs it.
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
manifest = (ROOT / "androidApp/src/main/AndroidManifest.xml").read_text()
namespace = re.search(r'namespace\s*=\s*"([^"]+)"', (ROOT / "androidApp/build.gradle.kts").read_text()).group(1)
pinned = json.loads((ROOT / "private/scripts/android_components.json").read_text())
found = {}
for tag, name in re.findall(r"<(activity|service|receiver|provider|application)\b[^>]*?android:name=\"([^\"]+)\"", manifest, re.S):
    found[(namespace + name) if name.startswith(".") else name] = tag
problems = []
for name, tag in found.items():
    if pinned.get(name) != tag:
        problems.append(f"{name} ({tag}) is not pinned in android_components.json")
for name in pinned:
    if name not in found:
        problems.append(f"{name} is pinned but not in the manifest")
    package, _, cls = name.rpartition(".")
    declared = any(
        re.search(rf"^package {re.escape(package)}$", text, re.M) and re.search(rf"\bclass {cls}\b", text)
        for text in (p.read_text() for p in ROOT.glob("**/src/*/kotlin/**/*.kt") if "build" not in p.parts)
    )
    if not declared:
        problems.append(f"no Kotlin class {name}")
print("\n".join(problems) or f"android components: {len(pinned)} pinned names ok")
sys.exit(1 if problems else 0)
