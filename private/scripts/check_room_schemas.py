#!/usr/bin/env python3
"""Fails when a Room schema's `identityHash` differs from the pinned list (a re-arrangement must not change it).

Every `**/schemas/<DatabaseClass>/<version>.json` that Room writes is read; its database class name (the folder name's
last segment, so a package move keeps the key) and version are looked up in `private/scripts/room_identity_hashes.json`.
A real schema change needs the owner's approval, then `--update` rewrites the list.

Run: python3 private/scripts/check_room_schemas.py            (part of ./dev check)
     python3 private/scripts/check_room_schemas.py --update   (rewrites the list after an approved schema change)
"""
import json
import pathlib
import sys

PINNED = pathlib.Path("private/scripts/room_identity_hashes.json")


def current() -> dict[str, str]:
    """Hash per `<DatabaseClass>/<version>` for every schema file in the project."""
    found: dict[str, str] = {}
    for path in sorted(pathlib.Path(".").rglob("schemas/*/*.json")):
        text = str(path)
        if "/build/" in text or ".gradle" in text:
            continue
        data = json.loads(path.read_text(encoding="utf-8"))
        database = path.parent.name.rsplit(".", 1)[-1]
        found[f"{database}/{path.stem}"] = data["database"]["identityHash"]
    return found


def main() -> int:
    found = current()
    if "--update" in sys.argv:
        PINNED.write_text(json.dumps(found, indent=2, sort_keys=True) + "\n", encoding="utf-8")
        print(f"Pinned {len(found)} schema hashes.")
        return 0
    pinned = json.loads(PINNED.read_text(encoding="utf-8")) if PINNED.exists() else {}
    problems = [
        f"{key}: {found.get(key, 'missing')} but pinned {pinned.get(key, 'not pinned')}"
        for key in sorted(set(found) | set(pinned))
        if found.get(key) != pinned.get(key)
    ]
    if problems:
        print("Room schema hash changed (a structure-only change must keep it; a real change needs approval):")
        print("\n".join(problems))
        return 1
    print(f"Room schema hashes unchanged: {len(found)} databases.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
