#!/usr/bin/env python3
"""Fails when this app's Windows installer upgrade code is missing, is not a UUID, or belongs to another of the owner's
apps (listed in `private/scripts/other_apps_upgrade_codes.txt`). Windows treats two MSIs with the same upgrade code as
one product, so installing one removes the other: SeaQ Studio 1.0.0 to 1.0.11 shared this app's code and the two
could not both be installed (29 December 2026). Run: python3 private/scripts/check_app_identity.py (part of
./dev check). Standard library only."""
import pathlib
import re
import sys

BUILD_FILE = pathlib.Path("desktopApp/build.gradle.kts")
OTHER_APPS = pathlib.Path("private/scripts/other_apps_upgrade_codes.txt")
UUID = r"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"


def other_codes() -> dict[str, str]:
    """The other apps' codes from the list file: one `<uuid> <app name>` per line; `#` starts a comment."""
    codes = {}
    for line in OTHER_APPS.read_text(encoding="utf-8").splitlines():
        line = line.split("#", 1)[0].strip()
        if line:
            code, _, app = line.partition(" ")
            codes[code.lower()] = app.strip() or "another app"
    return codes


def main() -> int:
    found = re.findall(r'upgradeUuid\s*=\s*"([^"]*)"', BUILD_FILE.read_text(encoding="utf-8"))
    if len(found) != 1:
        print(f"{BUILD_FILE} must set upgradeUuid exactly once; found {len(found)}.")
        return 1
    code = found[0].lower()
    if not re.fullmatch(UUID, code):
        print(f"upgradeUuid '{found[0]}' is not a lower-case UUID.")
        return 1
    taken = other_codes()
    if code in taken:
        print(f"upgradeUuid {code} belongs to {taken[code]}: installing either app on Windows would remove the other.")
        print("Give this app its own code (uuidgen) and list the old one in " + str(OTHER_APPS) + ".")
        return 1
    print(f"Windows upgrade code {code} is this app's own ({len(taken)} other apps' codes checked).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
