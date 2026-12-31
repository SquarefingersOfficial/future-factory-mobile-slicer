"""Human readable library report, diffed against the previously committed output."""
import json
import os

from tree import KINDS


def load_previous(out_dir):
    try:
        with open(os.path.join(out_dir, "printers.json"), encoding="utf-8") as f:
            p = json.load(f)
        with open(os.path.join(out_dir, "presets.json"), encoding="utf-8") as f:
            r = json.load(f)
        with open(os.path.join(out_dir, "manifest.json"), encoding="utf-8") as f:
            m = json.load(f)
    except (OSError, ValueError):
        return None
    return {"printers": _flatten_printers(p), "presets": _names(r), "counts": m.get("counts", {})}


def _flatten_printers(p):
    vendors, models, variants = set(), set(), set()
    for v in p["vendors"]:
        vendors.add(v["name"])
        for m in v["models"]:
            models.add((v["name"], m["name"]))
            for x in m["variants"]:
                variants.add((v["name"], m["name"], x["name"]))
    return {"vendors": vendors, "models": models, "variants": variants}


def _names(r):
    return {(r["kind"][i], r["vendors"][r["vendor"][i]], r["name"][i]) for i in range(len(r["name"]))}


def make_report(tree, stats, previous, out_dir):
    out = []
    w = out.append
    m = stats["manifest"]
    w("PocketKnife profile library report (Orca %s, format %d)" % (m["orca"], m["format"]))
    w("source tree sha256: " + m["sourceTreeSha256"])
    w("")
    w("Counts: " + ", ".join("%s %d" % (k, v) for k, v in m["counts"].items()))
    w("Files:")
    for f, i in m["files"].items():
        w("  %-14s %10d bytes" % (f, i["size"]))
    w("")
    cur = _flatten_printers(stats["printers"])
    curp = _names(stats["presets"])
    if previous is None:
        w("Diff: no previous library")
    else:
        for what in ("vendors", "models", "variants"):
            added = sorted(cur[what] - previous["printers"][what])
            removed = sorted(previous["printers"][what] - cur[what])
            w("%s: +%d -%d" % (what, len(added), len(removed)))
            for x in added[:50]:
                w("  + %s" % (x,))
            for x in removed[:50]:
                w("  - %s" % (x,))
        for k in range(4):
            a = sum(1 for x in curp - previous["presets"] if x[0] == k)
            b = sum(1 for x in previous["presets"] - curp if x[0] == k)
            w("presets %s: +%d -%d" % (KINDS[k], a, b))
    w("")
    w("Stripped keys unknown to the pinned engine (P2): %d keys, %d occurrences" % (len(stats["stripped_keys"]), sum(stats["stripped_keys"].values())))
    for k, n in sorted(stats["stripped_keys"].items(), key=lambda x: (-x[1], x[0])):
        w("  %6d  %s" % (n, k))
    w("Legacy keys renamed before the strip (handle_legacy): %d keys, %d occurrences; %d dropped (new key present or erased by Orca)" % (
        len(stats["legacy_renamed"]), sum(stats["legacy_renamed"].values()), sum(stats["legacy_dropped"].values())))
    for k, n in sorted(stats["legacy_renamed"].items(), key=lambda x: (-x[1], x[0])):
        w("  %6d  %s -> renamed, %d dropped" % (n, k, stats["legacy_dropped"].get(k, 0)))
    for k, n in sorted(stats["legacy_dropped"].items(), key=lambda x: (-x[1], x[0])):
        if k not in stats["legacy_renamed"]:
            w("  %6d  %s -> erased by Orca (percent value / dropped legacy key)" % (n, k))
    w("")
    w("Compatibility: %d presets with a condition; shapes used:" % stats["condition_presets"])
    for k, n in sorted(stats["shapes"].items()):
        w("  %6d  %s" % (n, k))
    w("compatible_prints(_condition) ignored in v1 (P4): %d presets" % stats["compatible_prints"])
    w("Known issues hit (P3): %d dangling names skipped, %d BOM files read as utf-8-sig" % (len(stats["dangling_skipped"]), len(stats["bom_files"])))
    for d in stats["dangling_skipped"]:
        w("  dangling %s" % (d,))
    for f in stats["bom_files"]:
        w("  BOM %s" % f)
    w("Patched presets (patches.json): %d" % len(stats["patches"]))
    for label, n in stats["patches"]:
        w("  %s: %d keys" % (label, n))
    w("Warnings: %d unlisted files" % len(tree.warnings))
    for x in tree.warnings:
        w("  " + x)
    if stats.get("models_without_variants"):
        w("Models without an instantiable variant (not in printers.json): %d" % len(stats["models_without_variants"]))
        for x in stats["models_without_variants"]:
            w("  " + x)
    if stats.get("unmatched_plate_names"):
        w("not_support_bed_type names matching no plate (ignored): %d" % len(stats["unmatched_plate_names"]))
        for x in stats["unmatched_plate_names"]:
            w("  " + x)
    return "\n".join(out) + "\n"
