#!/usr/bin/env python3
"""Keeps the newest 14 backups plus the newest one of each of the 8 most recent older weeks. Run daily from cron."""
import datetime
import os
import re
import sys

directory = os.path.expanduser("~/mixledger-backups")
dry = "--dry-run" in sys.argv
files = sorted((f for f in os.listdir(directory) if re.fullmatch(r"\d{8}T\d{6}Z\.mlb", f)), reverse=True)
keep = set(files[:14])
weeks = {}
for f in files[14:]:
    iso = datetime.datetime.strptime(f[:15], "%Y%m%dT%H%M%S").isocalendar()
    weeks.setdefault((iso[0], iso[1]), f)  # files are newest-first, so the first one seen is the week's newest
keep.update(weeks[w] for w in sorted(weeks, reverse=True)[:8])
for f in files:
    if f not in keep:
        print(("would delete " if dry else "deleting ") + f)
        if not dry:
            os.remove(os.path.join(directory, f))
print(f"{len(keep)} kept, {len(files) - len(keep)} pruned")
