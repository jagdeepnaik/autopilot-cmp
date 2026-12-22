#!/usr/bin/env python3
"""Prints the jvmTest results per module (tests, skipped, failed) from the Gradle test reports, and their total."""
import glob
import re
import sys

by = {}
for path in glob.glob("**/build/test-results/jvmTest/*.xml", recursive=True):
    head = open(path, encoding="utf-8").read(3000)
    found = re.search(r'tests="(\d+)" skipped="(\d+)" failures="(\d+)" errors="(\d+)"', head)
    if found:
        tests, skipped, failures, errors = map(int, found.groups())
        row = by.setdefault(path.split("/build/")[0], [0, 0, 0])
        row[0] += tests
        row[1] += skipped
        row[2] += failures + errors
for module, row in sorted(by.items()):
    print(module, row)
print("total tests", sum(r[0] for r in by.values()), "skipped", sum(r[1] for r in by.values()),
      "failed", sum(r[2] for r in by.values()))
sys.exit(1 if any(r[2] for r in by.values()) else 0)
