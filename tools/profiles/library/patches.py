"""Fixes for upstream presets that would make a printer fail (patches.json), applied to the loaded tree before anything is derived from it.

Entry: {kind, vendor, preset, copy_from: [sibling presets], keys: [...], why}. The preset gets each key with the value of its siblings.
Every sibling must set the key to the same value, and the preset must not set it itself: once upstream fixes the preset, or the siblings
diverge, the build fails and the entry has to be reviewed. Each patched key also needs an entry in orca_known_diffs.json.
"""
import json


def load(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def apply(tree, entries):
    """Patches tree records in place, collects defects in tree.errors. Returns [(preset label, number of keys)] for the report."""
    applied = []
    for e in entries:
        label = "%s %s/%s" % (e["kind"], e["vendor"], e["preset"])
        rec = tree.by_key.get((e["kind"], e["vendor"], e["preset"]))
        siblings = [tree.by_key.get((e["kind"], e["vendor"], n)) for n in e["copy_from"]]
        if rec is None or not siblings or None in siblings:
            tree.errors.append("patches.json: %s or one of its copy_from presets does not exist" % label)
            continue
        for key in e["keys"]:
            if key in rec.data:
                tree.errors.append("patches.json: %s sets %s itself now (upstream fix? review the entry)" % (label, key))
            elif any(key not in s.data or s.data[key] != siblings[0].data.get(key) for s in siblings):
                tree.errors.append("patches.json: the copy_from presets of %s do not agree on %s" % (label, key))
            else:
                rec.data[key] = siblings[0].data[key]
        applied.append((label, len(e["keys"])))
    return applied
