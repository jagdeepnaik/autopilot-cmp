#!/usr/bin/env python3
"""Counts product words in every core/ and foundation/ file against a baseline that only shrinks.

The reusable layers (core/, foundation/) never name the product. This check counts the words listed in WORDS,
case-insensitively, in each Kotlin, Gradle and manifest file under those folders and compares each file's count with
private/scripts/core_neutral_baseline.json. A file may only stay the same or improve:

    check_core_neutral.py            fails when any file counts more than its baseline (or is new and not zero)
    check_core_neutral.py --update   lowers the baseline to today's counts; it refuses to raise any number
    check_core_neutral.py --init     writes the first baseline (only when none exists yet)

Run from anywhere; paths are relative to the project root. Standard library only.
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
BASELINE = ROOT / "private/scripts/core_neutral_baseline.json"
LAYERS = ("core", "foundation")
SUFFIXES = (".kt", ".kts", ".xml", ".def", ".properties")
WORDS = ("autopilot", "sagarmeinyog", "sagar mein yog", "oceantg", "marinesamraj", "dgs", "zynk")
PATTERN = re.compile("|".join(re.escape(word) for word in WORDS), re.IGNORECASE)


def count() -> dict:
    """Returns {relative path: product-word count} for every file with at least one hit."""
    found = {}
    for layer in LAYERS:
        folder = ROOT / layer
        if not folder.is_dir():
            continue
        for path in folder.rglob("*"):
            parts = path.relative_to(ROOT).parts
            if "build" in parts or not path.is_file() or path.suffix not in SUFFIXES:
                continue
            hits = len(PATTERN.findall(path.read_text(encoding="utf-8", errors="replace")))
            if hits:
                found[str(path.relative_to(ROOT))] = hits
    return found


def main() -> int:
    today = count()
    saved = json.loads(BASELINE.read_text()) if BASELINE.exists() else {}
    worse = {path: (saved.get(path, 0), hits) for path, hits in today.items() if hits > saved.get(path, 0)}
    if "--init" in sys.argv:
        if BASELINE.exists():
            print("a baseline exists already: use --update")
            return 1
        BASELINE.write_text(json.dumps(dict(sorted(today.items())), indent=2) + "\n")
        print(f"baseline written: {sum(today.values())} product words in {len(today)} files")
        return 0
    if "--update" in sys.argv:
        if worse:
            for path, (before, hits) in sorted(worse.items()):
                print(f"refusing to raise {path}: {before} -> {hits}")
            return 1
        BASELINE.write_text(json.dumps(dict(sorted(today.items())), indent=2) + "\n")
        print(f"baseline updated: {sum(today.values())} product words in {len(today)} files")
        return 0
    for path, (before, hits) in sorted(worse.items()):
        print(f"{path}: {hits} product words, baseline {before}")
    print(f"core neutral words: {sum(today.values())} in {len(today)} files (baseline {sum(saved.values())})")
    return 1 if worse else 0


if __name__ == "__main__":
    sys.exit(main())
