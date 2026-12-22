#!/usr/bin/env python3
"""Write the tables of the documentation indexes from the pages themselves (docs foundation plan DC5).

Run from the repository root:

    python3 private/scripts/generate_doc_indexes.py           # rewrite every index table
    python3 private/scripts/generate_doc_indexes.py --check   # fail when an index is stale (``./dev check`` runs this)

What it writes, between the markers ``<!-- docs-index:begin -->`` and ``<!-- docs-index:end -->`` (the rest of each
index is written by hand and kept):

- ``private/docs/<folder>/00_INDEX.md`` for ``common``, ``foundation``, ``autopilot`` and ``learn``: one row per page with its
  number, its title and the first sentence of its Overview.
- ``private/docs/decisions/00_INDEX.md``: one row per decision record with its title, status, date and layer
  (foundation or AutoPilot; the layer lives in ``DECISION_LAYERS`` below, because a record is never rewritten).
- ``private/docs/00_INDEX.md``: the table of folders with their page counts.

A missing index of ``foundation`` or ``autopilot`` is created from the text in ``FOLDERS``; a folder that does not exist (a
new app deleted ``autopilot/``) is skipped. Standard library only.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

DOCS = Path("private/docs")
BEGIN = "<!-- docs-index:begin -->"
END = "<!-- docs-index:end -->"

# Folder -> (index title, intro written when the index file does not exist yet, one-line description for the main index)
FOLDERS = {
    "common": (
        "Common guides",
        "Reusable standards, tutorials and setup procedures for any CMP project: the project standard, Git, SSH, "
        "Windows builds and the home server. They are shared unchanged with the other CMP projects.",
        "Any CMP project: the project standard and migration guide, Git, SSH, Windows build and install guides, the "
        "home server and virtual machines.",
    ),
    "foundation": (
        "Foundation guides",
        "Guides for any app built on this platform's `core` layer (and `foundation` layer, when an app uses it): the "
        "module layers and the platform version. A new app keeps this folder.",
        "Any app on `core` and `foundation`: the module layers, the platform version and how to take platform fixes.",
    ),
    "autopilot": (
        "AutoPilot guides",
        "Guides that are only about AutoPilot: how it works, its commands, machines, installers, Chrome extension, "
        "Q&A data and phone monitor. A new app deletes this folder.",
        "AutoPilot only: how the app works, one-command builds, Windows and Linux builds, the Chrome extension, saved "
        "progress, the phone monitor.",
    ),
}
DECISION_LAYERS = {"C01": "autopilot", "C02": "foundation", "C03": "foundation", "C04": "autopilot", "C05": "autopilot"}
FENCE = re.compile(r"^\s*(```|~~~)")


def clean(text: str) -> str:
    """Plain text for a table cell: links reduced to their label, bold and trailing label dropped."""
    text = re.sub(r"\[([^\]]*)\]\([^)]*\)", r"\1", text)
    text = re.sub(r"^\*\*[^*]{1,40}\.\*\*\s*", "", text)  # a leading "**What it is.**" label says nothing
    text = text.replace("**", "").replace("|", "\\|")
    return re.sub(r"\s+", " ", text).strip()


def first_sentence(text: str) -> str:
    """The first sentence of the first real paragraph or bullet of the Overview section."""
    lines = text.split("\n")
    try:
        start = next(i for i, line in enumerate(lines) if line.strip() == "## Overview") + 1
    except StopIteration:
        return ""
    blocks: list[list[str]] = []
    current: list[str] | None = None
    in_code = False
    for line in lines[start:]:
        if FENCE.match(line):
            in_code = not in_code
            current = None
            continue
        if in_code:
            continue
        if line.startswith("## "):
            break
        stripped = line.strip()
        if not stripped or stripped.startswith(("#", "|", "<!--", ">")):
            current = None
        elif re.match(r"^(?:[-*]|\d+\.)\s+", stripped):
            current = [re.sub(r"^(?:[-*]|\d+\.)\s+", "", stripped)]
            blocks.append(current)
        elif current is None:
            current = [stripped]
            blocks.append(current)
        else:
            current.append(stripped)
    body = next((" ".join(b) for b in blocks if not " ".join(b).rstrip().endswith(":")), "")
    sentence = clean(body)
    match = re.search(r"(?<=[.!?])\s+(?=[A-Z`*\[(])", sentence)
    if match:
        sentence = sentence[: match.start()]
    return sentence if len(sentence) <= 220 else sentence[:217].rsplit(" ", 1)[0] + "…"


def title_of(text: str) -> str:
    """The page's title without its number."""
    heading = next((line[2:].strip() for line in text.split("\n") if line.startswith("# ")), "")
    return clean(re.sub(r"^\d+\s*[—·-]\s*", "", heading))


def pages(folder: Path) -> list[Path]:
    return sorted((p for p in folder.glob("*.md") if p.name != "00_INDEX.md"), key=lambda p: (p.name[:2], p.name))


def guide_table(folder: Path) -> str:
    rows = ["| No. | Guide | What it covers |", "|---|---|---|"]
    for page in pages(folder):
        text = page.read_text(encoding="utf-8")
        rows.append(f"| {page.name[:2]} | [{title_of(text)}]({page.name}) | {first_sentence(text)} |")
    return "\n".join(rows)


def decision_table(folder: Path) -> str:
    rows = ["| ID | Decision | Layer | Status | Date |", "|---|---|---|---|---|"]
    for page in pages(folder):
        text = page.read_text(encoding="utf-8")
        ident = page.name.split("_")[0]
        status = re.search(r"\*\*Status:\*\* ([^·\n]+?)\s*(?:·|$)", text, re.MULTILINE)
        date = re.search(r"\*\*Date:\*\* ([^·\n]+?)\s*(?:·|$)", text, re.MULTILINE)
        heading = next((line[2:].strip() for line in text.split("\n") if line.startswith("# ")), "")
        title = clean(re.sub(r"^[A-Z]\d+\s*[—·-]\s*", "", heading))
        rows.append(
            f"| [{ident}]({page.name}) | {title} | {DECISION_LAYERS.get(ident, 'AutoPilot')} | "
            f"{status.group(1).strip() if status else ''} | {date.group(1).strip() if date else ''} |"
        )
    return "\n".join(rows)


def main_table() -> str:
    rows = ["| Group | Pages | Contents |", "|---|---|---|"]
    for name, (title, _, blurb) in FOLDERS.items():
        if not (DOCS / name).is_dir():  # a new app deletes autopilot/
            continue
        count = len(pages(DOCS / name))
        rows.append(f"| [{title if name != 'learn' else 'Learn'}]({name}/00_INDEX.md) | {count} | {blurb} |")
    rows.append(
        f"| [Decisions](decisions/00_INDEX.md) | {len(pages(DOCS / 'decisions'))} | Why the app's big choices were made: one "
        "record per decision (`C01`, `C02` …), each marked foundation or autopilot. |"
    )
    rows.append(
        "| [Shared with AMC](shared/00_INDEX.md) | - | The API contract and other documents the backend and the app "
        "share. A read-only copy: the source is `~/Projects/Agents/AmcAutoPilotHub/docs/shared/`, copied into both projects by the "
        "hub's `tools/sync_shared_docs.py`. |"
    )
    if (DOCS / "brand").is_dir():
        rows.append(
            "| [AutoPilot's logos](brand/README.md) | 1 | AutoPilot's logo and app icon files. AutoPilot only; a new app deletes this folder. |"
        )
    return "\n".join(rows)


def skeleton(name: str) -> str:
    title, intro, _ = FOLDERS[name]
    others = " · ".join(f"[{FOLDERS[o][0]}](../{o}/00_INDEX.md)" for o in FOLDERS if o != name and o != "learn")
    return (
        f"# {title}\n\n[All documentation](../00_INDEX.md) · {others}\n\n{intro}\n\n"
        f"The table is written by `private/scripts/generate_doc_indexes.py` from each page's title and the first sentence "
        f"of its Overview; `./dev check` fails when it is out of date.\n\n{BEGIN}\n{END}\n"
    )


def with_table(text: str, table: str, header_start: str) -> str:
    """Puts the table between the markers, creating them on the first run in place of the hand-written table."""
    block = f"{BEGIN}\n{table}\n{END}"
    if BEGIN in text:
        return re.sub(re.escape(BEGIN) + r".*?" + re.escape(END), lambda _: block, text, count=1, flags=re.S)
    lines = text.split("\n")
    start = next(i for i, line in enumerate(lines) if line.startswith(header_start))
    end = start
    while end < len(lines) and lines[end].startswith("|"):
        end += 1
    return "\n".join(lines[:start] + block.split("\n") + lines[end:])


def build() -> dict[Path, str]:
    """Every index file and its new content."""
    out: dict[Path, str] = {}
    for name in FOLDERS:
        if not (DOCS / name).is_dir():
            continue
        index = DOCS / name / "00_INDEX.md"
        text = index.read_text(encoding="utf-8") if index.exists() else skeleton(name)
        out[index] = with_table(text, guide_table(DOCS / name), "| No. |")
    decisions = DOCS / "decisions" / "00_INDEX.md"
    out[decisions] = with_table(decisions.read_text(encoding="utf-8"), decision_table(DOCS / "decisions"), "| ID |")
    main = DOCS / "00_INDEX.md"
    out[main] = with_table(main.read_text(encoding="utf-8"), main_table(), "| Group |")
    return out


def main() -> int:
    check = "--check" in sys.argv
    stale = []
    for path, content in build().items():
        current = path.read_text(encoding="utf-8") if path.exists() else None
        if current != content:
            stale.append(path)
            if not check:
                path.write_text(content, encoding="utf-8")
    if check:
        for path in stale:
            print(f"{path}: the index is out of date (run python3 private/scripts/generate_doc_indexes.py)")
        print(f"Documentation indexes: {len(stale)} out of date.")
        return 1 if stale else 0
    print(f"Documentation indexes written: {len(stale)} changed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
