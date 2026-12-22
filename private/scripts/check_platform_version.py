#!/usr/bin/env python3
"""Checks the platform version: core/VERSION is MAJOR.MINOR.PATCH and CHANGELOG_PLATFORM.md has a heading for it.

Run from anywhere. Exit status 1 on a mismatch. Standard library only.
"""
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
version = (ROOT / "core/VERSION").read_text().strip()
changelog = (ROOT / "CHANGELOG_PLATFORM.md").read_text()
if not re.fullmatch(r"\d+\.\d+\.\d+", version):
    print(f"core/VERSION must be MAJOR.MINOR.PATCH, found {version!r}")
    sys.exit(1)
if f"## [{version}]" not in changelog:
    print(f"CHANGELOG_PLATFORM.md has no heading for {version}")
    sys.exit(1)
print(f"platform version {version}: ok")
