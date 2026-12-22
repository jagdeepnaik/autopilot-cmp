#!/usr/bin/env python3
"""Check relative Markdown links (files and #heading anchors) in the tracked docs.

Usage: private/scripts/check_doc_links.py [--fix-missing] [paths...]
Default paths: AGENTS.md, README.md and private/docs. Exits 1 when a link is broken.
--fix-missing turns a link to a missing file into plain text (keeps the label), for guides
copied from another project whose project-specific targets don't exist here.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
LINK = re.compile(r"(?<!!)\[((?:[^\]`]|`[^`]*`)+)\]\(([^)\s]+)\)")
CODE_SPAN = re.compile(r"`[^`]*`")
CODE_FENCE = re.compile(r"^\s*(```|~~~)")


def slug(heading: str) -> str:
    """GitHub's anchor for a heading."""
    text = re.sub(r"[`*_]|<[^>]+>", "", heading.strip().lower())
    text = re.sub(r"\[([^\]]*)\]\([^)]*\)", r"\1", text)
    text = re.sub(r"[^\w\- ]", "", text, flags=re.UNICODE)
    return text.replace(" ", "-")


def anchors(path: Path) -> set:
    seen, result, fenced = {}, set(), False
    for line in path.read_text(encoding="utf-8").splitlines():
        if CODE_FENCE.match(line):
            fenced = not fenced
            continue
        if fenced or not line.startswith("#"):
            continue
        base = slug(line.lstrip("#"))
        count = seen.get(base, 0)
        seen[base] = count + 1
        result.add(base if count == 0 else f"{base}-{count}")
    return result


def markdown_files(args):
    targets = [Path(a) for a in args] or [ROOT / "AGENTS.md", ROOT / "README.md", ROOT / "private/docs"]
    for target in targets:
        target = target if target.is_absolute() else ROOT / target
        if target.is_dir():
            yield from sorted(target.rglob("*.md"))
        elif target.exists():
            yield target


def main() -> int:
    args = [a for a in sys.argv[1:] if a != "--fix-missing"]
    fix = "--fix-missing" in sys.argv
    broken = 0
    for file in markdown_files(args):
        text = file.read_text(encoding="utf-8")
        changed = text

        def check(match):
            nonlocal broken
            label, href = match.group(1), match.group(2)
            if re.match(r"^[a-z]+:", href) or href.startswith("mailto:"):
                return match.group(0)
            path_part, _, anchor = href.partition("#")
            target = (file.parent / path_part).resolve() if path_part else file
            if not target.exists():
                if fix and target.suffix == ".md":
                    return label
                broken += 1
                print(f"{file.relative_to(ROOT)}: missing file {href}")
                return match.group(0)
            if anchor and target.suffix == ".md" and anchor not in anchors(target):
                broken += 1
                print(f"{file.relative_to(ROOT)}: missing anchor {href}")
            return match.group(0)

        # Links inside code (fenced blocks and `spans`) are examples, not links.
        out, fenced = [], False
        for line in text.split("\n"):
            if CODE_FENCE.match(line):
                fenced = not fenced
                out.append(line)
            elif fenced:
                out.append(line)
            else:
                # A link that starts inside a code span is an example; one with code in its label is a link.
                spans = [m.span() for m in CODE_SPAN.finditer(line)]
                out.append(LINK.sub(
                    lambda m: m.group(0) if any(a <= m.start() < b for a, b in spans) else check(m), line
                ))
        changed = "\n".join(out)
        if fix and changed != text:
            file.write_text(changed, encoding="utf-8")
    if broken:
        print(f"{broken} broken link(s).")
        return 1
    print("All documentation links resolve.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
