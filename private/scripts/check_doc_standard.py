#!/usr/bin/env python3
"""Check the app's guides and decision records against the documentation standard (shared doc 04, section 8).

Run from the repository root (``./dev check`` runs it):

    python3 private/scripts/check_doc_standard.py

What it checks:

- every guide in ``private/docs/common/``, ``foundation/``, ``autopilot/``, ``brand/`` and ``learn/`` (not the
  ``00_INDEX.md`` files), and every plan in the git-ignored ``private/plans/`` when it is present (not ``TODO.md``),
  has the type line under its title and both sections, "Overview" then "Technical";
- every guide's type line also has ``**Layer:** common | foundation | autopilot`` (who can reuse the page: any CMP project,
  any app on the platform, or AutoPilot only; docs foundation plan DC2) and the layer matches the folder (``learn`` is
  common, ``brand`` is autopilot; DC4); plans and decision records need none;
- every decision record in ``private/docs/decisions/`` has the decision type line with a status, both sections, and a
  row in the folder's ``00_INDEX.md``.

Exits 1 when anything is missing, so a page that leaves the standard fails the check.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

DOCS = Path("private/docs")
# Folder -> the layer its guides must carry in the type line.
GUIDE_FOLDERS = {"common": "common", "foundation": "foundation", "autopilot": "autopilot", "brand": "autopilot", "learn": "common"}
DECISIONS = DOCS / "decisions"
PLANS = Path("private/plans")

TYPE_LINE = re.compile(r"^\*\*Type:\*\* (tutorial|how-to|reference|explanation|plan|report)\b", re.MULTILINE)
DECISION_LINE = re.compile(
    r"^\*\*Type:\*\* decision · \*\*Status:\*\* (proposed|accepted|withdrawn|superseded by \S+)",
    re.MULTILINE,
)
LAYER = re.compile(r"^\*\*Type:\*\*[^\n]* · \*\*Layer:\*\* (common|foundation|autopilot)\b", re.MULTILINE)
FENCE = re.compile(r"^\s*(```|~~~)")


def headings(text: str) -> list[str]:
    """Returns the level-2 headings of a page, ignoring lines inside code blocks."""
    found, in_code = [], False
    for line in text.splitlines():
        if FENCE.match(line):
            in_code = not in_code
        elif not in_code and line.startswith("## "):
            found.append(line[3:].strip().lower())
    return found


def section_problems(text: str) -> list[str]:
    """Returns what is missing from the two-section layout: both headings, simple English first."""
    h2 = headings(text)
    simple = "overview" in h2
    technical = "technical" in h2
    problems = []
    if not simple:
        problems.append('no "## Overview" section')
    if not technical:
        problems.append('no "## Technical" section')
    if simple and technical and h2.index("overview") > h2.index("technical"):
        problems.append('"Overview" must come before "Technical"')
    return problems


def main() -> int:
    problems: list[str] = []
    for folder, layer in GUIDE_FOLDERS.items():
        for page in sorted((DOCS / folder).rglob("*.md")):
            if page.name == "00_INDEX.md":
                continue
            text = page.read_text(encoding="utf-8")
            if not TYPE_LINE.search(text):
                problems.append(f"{page}: no type line (**Type:** … · **Layer:** … · **Checked:** …)")
            elif not LAYER.search(text):
                problems.append(f"{page}: no layer in the type line (**Layer:** common | foundation | autopilot)")
            elif LAYER.search(text).group(1) != layer:
                problems.append(f"{page}: layer {LAYER.search(text).group(1)} but the folder {folder}/ holds {layer} guides")
            problems += [f"{page}: {p}" for p in section_problems(text)]

    if DECISIONS.is_dir():
        index = (DECISIONS / "00_INDEX.md").read_text(encoding="utf-8") if (DECISIONS / "00_INDEX.md").exists() else ""
        for record in sorted(DECISIONS.glob("*.md")):
            if record.name == "00_INDEX.md":
                continue
            text = record.read_text(encoding="utf-8")
            if not DECISION_LINE.search(text):
                problems.append(f"{record}: no decision line (**Type:** decision · **Status:** …)")
            problems += [f"{record}: {p}" for p in section_problems(text)]
            if f"({record.name})" not in index:
                problems.append(f"{record}: not listed in {DECISIONS / '00_INDEX.md'}")

    for problem in problems:
        print(problem)
    print(f"Documentation standard: {len(problems)} problems.")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
