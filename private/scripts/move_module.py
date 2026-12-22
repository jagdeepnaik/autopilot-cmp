#!/usr/bin/env python3
"""Moves a Gradle module to a new folder and renames its code package everywhere in one step.

Usage: move_module.py <old gradle path> <new gradle path> <old package> <new package>
Example: move_module.py :core:automation :autopilot:automation com.amc.automation com.amc.autopilot.automation

It runs `git mv` on the module folder and on each source set's package folder, then replaces the Gradle path, the
folder path and the package name in Kotlin, Gradle, XML, `dev` and Markdown files (not in dated reports or decision
records). Run from the project root; review `git status` afterwards.
"""
import os
import re
import subprocess
import sys

old_gradle, new_gradle, old_pkg, new_pkg = sys.argv[1:5]
old_dir = old_gradle.strip(":").replace(":", "/")
new_dir = new_gradle.strip(":").replace(":", "/")
os.makedirs(os.path.dirname(new_dir), exist_ok=True)
subprocess.check_call(["git", "mv", old_dir, new_dir])
old_rel, new_rel = old_pkg.replace(".", "/"), new_pkg.replace(".", "/")
for root, dirs, _ in os.walk(new_dir):
    dirs[:] = [d for d in dirs if d != "build"]
    if root.endswith("/" + old_rel):
        target = root[: -len(old_rel)] + new_rel
        os.makedirs(os.path.dirname(target), exist_ok=True)
        subprocess.check_call(["git", "mv", root, target])
        dirs[:] = []
files = subprocess.check_output(["git", "ls-files"], text=True).split("\n")
skip = ("private/reports/", "private/docs/decisions/", "iosApp/")
for path in files:
    if not path or path.startswith(skip) or not path.endswith((".kt", ".kts", ".xml", ".def", ".md", ".py")) and path != "dev":
        continue
    if not os.path.exists(path):
        continue
    text = open(path, encoding="utf-8").read()
    new = re.sub(re.escape(old_pkg) + r"(?![A-Za-z0-9_])", new_pkg, text)
    new = new.replace(old_rel, new_rel)
    new = re.sub(re.escape(old_gradle) + r"(?![A-Za-z0-9_-])", new_gradle, new)
    new = new.replace(old_dir + "/", new_dir + "/")
    if new != text:
        open(path, "w", encoding="utf-8").write(new)
