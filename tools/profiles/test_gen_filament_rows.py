#!/usr/bin/env python3 -I
"""Every option on Orca's Filament / Cooling / Advanced pages (layout.json) is a generated row or in gen_filament_rows.EXCLUDE,
and FilamentGenerated.kt is up to date. usage: python3 -I tools/profiles/test_gen_filament_rows.py"""
import json, os, re, sys, importlib.util

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
src = open(os.path.join(ROOT, "tools/profiles/gen_filament_rows.py")).read().replace("\nmain()\n", "\n")
ns = {"__file__": os.path.join(ROOT, "tools/profiles/gen_filament_rows.py")}
exec(compile(src, "gen_filament_rows.py", "exec"), ns)
layout = json.load(open(os.path.join(ROOT, "tools/profiles/generated/layout.json")))["filament"]
kt = open(ns["DST"]).read()
rows = set(re.findall(r'GeneratedRow\(\n\s+key = "([a-z0-9_]+)"', kt))
missing = []
for page in layout:
    if page["title"] not in ns["PAGE_TO_TAB"]:
        continue
    for g in page["groups"]:
        for o in g["options"]:
            if o["key"] not in rows and o["key"] not in ns["EXCLUDE"]:
                missing.append(o["key"])
assert not missing, "page options neither generated nor excluded: %s" % missing
assert not (rows & set(ns["EXCLUDE"])), "excluded keys must not be rows"
assert all(ns["EXCLUDE"].values()), "every exclusion needs a reason"
print("ok: %d rows, %d excluded" % (len(rows), len(ns["EXCLUDE"])))
