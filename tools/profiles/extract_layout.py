#!/usr/bin/env python3 -I
"""Reads Orca's Tab.cpp (page / group / option order) and options.json (dumped by pk_dump_options)
and writes layout.json + a coverage report.   usage: extract_layout.py <Tab.cpp> <options.json> <out dir>"""
import json, re, sys

tab_cpp, options_json, out_dir = sys.argv[1:4]
src = open(tab_cpp, encoding="utf-8").read().split("\n")
opts = json.load(open(options_json))
known = opts["options"]

# (function signature, kind) in Tab.cpp -> which schema it feeds
# The printer pages are built by several functions: basic / G-code / notes pages, the Motion ability page, and the Extruder +
# Multimaterial pages (build_unregular_pages). Their pages are concatenated in this order.
BUILDERS = [
    ("void TabPrint::build()", "print"),
    ("void TabFilament::build()", "filament"),
    ("void TabPrinter::build_fff()", "printer"),
    ("PageShp TabPrinter::build_kinematics_page()", "printer"),
    ("void TabPrinter::build_unregular_pages(", "printer"),
]
page_re = re.compile(r'add_options_page\(\s*L\("([^"]+)"\)')
group_re = re.compile(r'new_optgroup\(\s*L\("([^"]*)"\)')
line_re = re.compile(r'Line\s+\w+\s*=\s*\{\s*L\("([^"]*)"')
key_re = re.compile(r'"([a-z][a-z0-9_]*)"')

def end_of(i):
    depth = 0
    for j in range(i, len(src)):
        depth += src[j].count("{") - src[j].count("}")
        if j > i and depth <= 0:
            return j
    return len(src) - 1

layout, report = {}, []
# Option calls whose key is not a string literal (loops over axes) cannot be read; the curated schemas list them by hand.
for sig, kind in BUILDERS:
    start = next((i for i, l in enumerate(src) if sig in l), None)
    if start is None:
        report.append(f"!! builder not found: {sig}"); continue
    pages, page, group, line_label = [], None, None, None
    for l in src[start:end_of(start) + 1]:
        code = l.split("//")[0]
        if m := page_re.search(code):
            page = {"title": m.group(1), "groups": []}; pages.append(page); group = None; continue
        if m := group_re.search(code):
            group = {"title": m.group(1), "options": []}; (page or pages[-1])["groups"].append(group); continue
        if m := line_re.search(code):
            line_label = m.group(1)
        if page is None: continue
        if group is None:
            group = {"title": "", "options": []}; page["groups"].append(group)
        # only option-bearing calls; wiki anchors / icon names never match a known option key in these calls
        if "append_single_option_line" in code or "append_option" in code or "get_option" in code or "append_extra_option" in code:
            for k in key_re.findall(code):
                if k in known and k not in [o["key"] for o in group["options"]]:
                    group["options"].append({"key": k, "line": line_label})
    layout.setdefault(kind, []).extend(pages)

placed = {k: set(o["key"] for p in layout.get(k, []) for g in p["groups"] for o in g["options"]) for k in layout}
key_lists = {"print": opts["print_keys"], "filament": opts["filament_keys"], "printer": opts["printer_keys"]}
report.append(f'Orca {opts["orca_version"]}: {len(known)} option definitions')
for kind, keys in key_lists.items():
    keys = set(keys); pl = placed.get(kind, set())
    mode = {}
    for k in pl:
        mode[known[k]["mode"]] = mode.get(known[k]["mode"], 0) + 1
    report.append(f"\n== {kind}: {len(keys)} preset keys, {len(pl)} placed on pages")
    report.append(f"   placed by mode: {mode}")
    unplaced = sorted(keys - pl)
    report.append(f"   in preset keys but on no page ({len(unplaced)}): " + ", ".join(unplaced))
    extra = sorted(pl - keys)
    report.append(f"   on a page but not in preset keys ({len(extra)}): " + ", ".join(extra))
    types = {}
    for k in keys:
        if k in known: types[known[k]["type"]] = types.get(known[k]["type"], 0) + 1
    report.append(f"   types: {types}")
    missing = sorted(k for k in keys if k not in known)
    report.append(f"   keys with no definition ({len(missing)}): " + ", ".join(missing))
    for p in layout.get(kind, []):
        report.append(f'   page "{p["title"]}": ' + ", ".join(f'{g["title"] or "-"}({len(g["options"])})' for g in p["groups"]))
json.dump(layout, open(f"{out_dir}/layout.json", "w"), indent=1)
open(f"{out_dir}/coverage.txt", "w").write("\n".join(report) + "\n")
print("\n".join(report))
