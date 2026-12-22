#!/usr/bin/env python3
"""Fails when a feature's code is outside its standard packages, or its data and domain packages use Compose.

A feature `feature/<name>` keeps its Kotlin code in `com.amc.<name>.data`, `.domain` and `.ui` (screens, components,
navigation, util). `monitor` is three product areas, each with its own data, domain and ui (`qa`, `live`, `smy`), plus
`kit` (shared parts of its screens). `data` and `domain` never import Compose (`androidx.compose`): they hold no UI.

Run from anywhere; standard library only. `./dev check` runs it.
"""
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
AREAS = {"monitor": {"qa", "live", "smy", "kit"}}
LAYERS = {"data", "domain", "ui"}


def main() -> int:
    problems = []
    for build in sorted(ROOT.glob("feature/*/build.gradle.kts")):
        name = build.parent.name
        if name == "shared":
            continue
        for path in sorted(build.parent.glob("src/*Main/kotlin/**/*.kt")):
            relative = path.relative_to(ROOT).as_posix()
            parts = path.relative_to(build.parent / "src").parts[2:]  # after <set>/kotlin
            package = [p for p in parts[:-1]][2:]  # drop com/amc, then <name>
            if len(package) < 2 or package[0] != name:
                problems.append(f"{relative}: not under com/amc/{name}/")
                continue
            inside = package[1:]
            if inside[0] in AREAS.get(name, set()):
                layer = inside[1] if len(inside) > 1 and inside[0] != "kit" else inside[0]
                if inside[0] == "kit":
                    continue
            else:
                layer = inside[0]
            if layer not in LAYERS:
                problems.append(f"{relative}: package is not data, domain or ui")
                continue
            if layer != "ui" and re.search(r"^import androidx\.compose", path.read_text(encoding="utf-8"), re.M):
                problems.append(f"{relative}: {layer} code imports Compose")
    print("\n".join(problems) or "Feature packages: every file is in data, domain or ui, and data and domain use no Compose.")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
