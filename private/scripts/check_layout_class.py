#!/usr/bin/env python3
"""Fails when a feature measures the window itself instead of reading its layout class.

Feature screens read `layoutClass()`, `isPhoneLayout()`, `isWideLayout()`, `fitsTwoPanes()` or `addsInHeader()` from
`core:ui`; only `core:ui` and the app frames decide the class, so a layout made for one kind of screen cannot change
another's. Run: python3 private/scripts/check_layout_class.py (part of ./dev check).
"""
import pathlib
import re
import sys

FORBIDDEN = re.compile(r"\b(windowWidth\(|LocalWindowInfo|MediumWindowWidth|ExpandedWindowWidth)")


def main() -> int:
    problems = []
    for path in sorted(pathlib.Path("feature").rglob("*.kt")):
        if "/build/" in str(path):
            continue
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            code = line.split("//")[0]
            if code.lstrip().startswith(("import ", "*")):
                continue
            if FORBIDDEN.search(code):
                problems.append(f"{path}:{number}: {line.strip()}")
    if problems:
        print("Features must read the layout class (core:ui com.amc.ui.layout), not measure the window:")
        print("\n".join(problems))
        return 1
    print("Every feature reads its layout class.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
