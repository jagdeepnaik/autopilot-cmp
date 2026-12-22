#!/usr/bin/env python3
"""Fails when AutoPilot's words appear in the reusable guides where they were not already (docs foundation plan DC6).

The guides in ``private/docs/common/`` (any CMP project) and ``private/docs/foundation/`` (any app on the platform)
are copied into every new app, so they should not carry AutoPilot's brand, domain or product words. The words are the
list of ``check_core_neutral.py`` (autopilot, institute, exam, sea time or service, NRI, booking, vault, DGS), counted per
page over the whole text and compared with ``private/scripts/docs_neutral_baseline.json``: a page may have at most
its listed count, and a page not listed may have none. The generated ``00_INDEX.md`` files are not counted. The
baseline only shrinks, like the code's.

Run: python3 private/scripts/check_doc_neutral.py            (part of ./dev check)
     python3 private/scripts/check_doc_neutral.py --update   (rewrites the baseline; refuses to raise a number,
                                                              except to create it the first time)

To lower a count, reword the page or move the AutoPilot text into a page in ``private/docs/autopilot/`` and link to it.
"""
import importlib.util
import json
import pathlib
import sys

SCRIPTS = pathlib.Path(__file__).resolve().parent
BASELINE = pathlib.Path("private/scripts/docs_neutral_baseline.json")
FOLDERS = ("common", "foundation")
DOCS = pathlib.Path("private/docs")


def word_list():
    """The product words, taken from the code's neutral-word check so there is one list."""
    spec = importlib.util.spec_from_file_location("check_core_neutral", SCRIPTS / "check_core_neutral.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module.PATTERN


def counts() -> dict[str, int]:
    words = word_list()
    found: dict[str, int] = {}
    for folder in FOLDERS:
        for page in sorted((DOCS / folder).glob("*.md")):
            if page.name == "00_INDEX.md":
                continue
            hits = len(words.findall(page.read_text(encoding="utf-8")))
            if hits:
                found[str(page)] = hits
    return found


def main() -> int:
    found = counts()
    allowed: dict[str, int] = json.loads(BASELINE.read_text(encoding="utf-8")) if BASELINE.exists() else {}
    if "--update" in sys.argv:
        first = not BASELINE.exists()
        raised = [] if first else [f"{p}: {allowed.get(p, 0)} -> {n}" for p, n in found.items() if n > allowed.get(p, 0)]
        if raised:
            print("Refusing to raise the baseline; reword the page or move the AutoPilot text to private/docs/autopilot/:")
            print("\n".join(raised))
            return 1
        BASELINE.write_text(json.dumps(found, indent=2, sort_keys=True) + "\n", encoding="utf-8")
        print(f"Docs baseline written: {len(found)} pages, {sum(found.values())} words.")
        return 0
    problems = [
        f"{page}: {count} AutoPilot words, allowed {allowed.get(page, 0)}"
        for page, count in found.items()
        if count > allowed.get(page, 0)
    ]
    if problems:
        print("The reusable guides (common/ and foundation/) must not gain AutoPilot words; reword or move them to autopilot/:")
        print("\n".join(problems))
        return 1
    shrunk = sum(1 for page, count in allowed.items() if found.get(page, 0) < count)
    note = f" ({shrunk} pages hold fewer than allowed: run with --update to shrink the baseline)" if shrunk else ""
    print(f"The reusable guides are no more AutoPilot-specific than the baseline: {sum(found.values())} words in {len(found)} pages{note}.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
