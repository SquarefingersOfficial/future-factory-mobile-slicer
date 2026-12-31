"""Build the PocketKnife profile library from Orca's resources/profiles.

usage: python3 -I build_library.py <orca>/resources/profiles <options.json> <out dir> [--check]
Writes manifest.json, pack.jsonl, presets.json, printers.json, compat.json, defaults.json into <out dir> and
library-report.txt next to it. --check rebuilds in a temp dir and fails if the committed output differs.
"""
import hashlib
import json
import os
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import compat  # noqa: E402
import legacy  # noqa: E402
import patches  # noqa: E402
import printers  # noqa: E402
import report  # noqa: E402
import semantics  # noqa: E402
import tree as treemod  # noqa: E402
import writers  # noqa: E402
from tree import KINDS, BuildError  # noqa: E402

FORMAT_VERSION = 1
KIND_KEYS = {"machine": "printer_keys", "filament": "filament_keys", "process": "print_keys"}
# Fields flattened into presets.json for list rows (filament list, process list).
# Orca's nullable per-extruder filament override keys (PrintConfig.cpp `filament_extruder_override_keys` 97-117 plus the four separately
# defined ones listed in `is_filament_extruder_override_key` 132-139). Their option definition copies the printer-side default (0.8, 0%, ...),
# but the config a filament preset starts from has them nil ("override disabled"), so defaults.json carries `nil` for them.
FILAMENT_OVERRIDE_KEYS = [
    "filament_retraction_length", "filament_z_hop", "filament_z_hop_types", "filament_retract_lift_above", "filament_retract_lift_below",
    "filament_retract_lift_enforce", "filament_retraction_speed", "filament_deretraction_speed", "filament_retract_restart_extra",
    "filament_retraction_minimum_travel", "filament_retract_length_toolchange", "filament_retract_restart_extra_toolchange",
    "filament_wipe_distance", "filament_retract_when_changing_layer", "filament_wipe", "filament_retract_before_wipe",
    "filament_retract_after_wipe", "filament_long_retractions_when_cut", "filament_retraction_distances_when_cut",
    "filament_retract_length_nc", "filament_ironing_flow", "filament_ironing_spacing", "filament_ironing_inset", "filament_ironing_speed",
]
SUMMARY = {
    "filament": ["filament_type", "filament_vendor", "default_filament_colour", "nozzle_temperature"],
    "process": ["layer_height", "sparse_infill_density", "wall_loops"],
}


def first(v):
    if isinstance(v, list):
        return v[0] if v else ""
    return v


def renamed_from_names(data, name):
    """Explicit old names of a preset like Orca: the `renamed_from` key (`;` separated list, `unescape_strings_cstyle`; PresetBundle.cpp 8485).
    Orca also derives one for a preset with neither `renamed_from` nor `alias` and an `@` in its name (the name with the `@` removed,
    `resolve_vendor_preset` 7935-7942); that is NOT stored (11k rows): the app derives it from the name. That is only right while no
    preset has an `alias` key, so the build fails if one appears."""
    if data.get("alias"):
        raise BuildError("preset %r has an alias: the app derives implicit renamed_from names from the name, extend presets.json" % name)
    raw = data.get("renamed_from")
    if isinstance(raw, list):
        names = [str(x) for x in raw]
    elif isinstance(raw, str):
        names = raw.split(";")
    else:
        names = []
    return [n for n in names if n]


def load_known_issues(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def build(profiles_dir, options_path, out_dir, known_issues_path=None, previous_dir=None, patches_path=None):
    """Builds into out_dir. Returns (tree, stats). Raises BuildError listing every defect."""
    with open(options_path, encoding="utf-8") as f:
        opts_file = json.load(f)
    options = opts_file["options"]
    defaults = {kind: {k: options[k]["default"] for k in opts_file[kk] if k in options} for kind, kk in KIND_KEYS.items()}
    for k in FILAMENT_OVERRIDE_KEYS:
        if k in defaults["filament"]:
            if not options[k]["nullable"]:
                raise BuildError("filament override key %s is not nullable in options.json (update FILAMENT_OVERRIDE_KEYS)" % k)
            defaults["filament"][k] = "nil"
    known_keys = set(options)
    known_issues = load_known_issues(known_issues_path or os.path.join(HERE, "known_issues.json"))
    stats = {}

    tree = treemod.load_tree(profiles_dir)

    # BOM files: known issue or defect
    allowed_bom = set(known_issues.get("bom_files", []))
    bom_seen = set(tree.bom_files)
    for f in sorted(bom_seen - allowed_bom):
        tree.errors.append("UTF-8 BOM in %s (add to known_issues.json bom_files if it is an upstream defect)" % f)
    for f in sorted(allowed_bom - bom_seen):
        tree.errors.append("known_issues.json lists BOM file that no longer has one (remove it): %s" % f)
    stats["bom_files"] = sorted(bom_seen & allowed_bom)

    if tree.errors:
        raise BuildError("\n".join(tree.errors[:200]) + ("\n... %d errors" % len(tree.errors) if len(tree.errors) > 200 else ""))

    stats["patches"] = patches.apply(tree, patches.load(patches_path or os.path.join(HERE, "patches.json")))
    if tree.errors:
        raise BuildError("\n".join(tree.errors[:200]))

    tree.errors.extend(semantics.check(tree, defaults, set(FILAMENT_OVERRIDE_KEYS)))
    if tree.errors:
        raise BuildError("\n".join(tree.errors[:200]))

    universal, by_variant = compat.build_compat(tree, defaults, known_issues, stats)
    printers_json = printers.build_printers(tree, defaults, options, stats)
    if tree.errors:
        raise BuildError("\n".join(tree.errors[:200]))

    # Orca's handle_legacy renames come first, so a legacy key reaches the pack under its modern name (only keys still unknown are stripped).
    renamed, rename_dropped = {}, {}
    stripped_counter = {}
    stripped = [treemod.strip_unknown(r, known_keys, stripped_counter, renamed, rename_dropped) for r in tree.records]
    stats["legacy_renamed"] = renamed
    stats["legacy_dropped"] = rename_dropped
    stats["stripped_keys"] = stripped_counter

    os.makedirs(out_dir, exist_ok=True)
    offsets, lengths = writers.write_pack(os.path.join(out_dir, "pack.jsonl"), tree, stripped)

    from flatten import Flattener
    flat = Flattener(defaults)
    vendors = sorted(tree.vendors)
    vidx = {v: i for i, v in enumerate(vendors)}
    summary = {}
    for kind, keys in SUMMARY.items():
        for k in keys:
            summary[k] = [str(first(flat.get(r, k, ""))) if r.kind == kind else None for r in tree.records]
    presets = {
        "vendors": vendors,
        "kind": [KINDS.index(r.kind) for r in tree.records],
        "vendor": [vidx[r.vendor] for r in tree.records],
        "name": [r.name for r in tree.records],
        "offset": offsets,
        "length": lengths,
        "parent": [r.parent.index if r.parent else -1 for r in tree.records],
        "includes": [[i.index for i in r.includes] for r in tree.records],
        "instantiable": [r.instantiable for r in tree.records],
        "summary": summary,
        # Sparse: record index (string) -> old names, for the parent lookup (Orca `m_map_system_profile_renamed`).
        "renamedFrom": {str(r.index): n for r in tree.records for n in [renamed_from_names(r.data, r.name)] if n},
    }
    writers.write_pretty(os.path.join(out_dir, "presets.json"), presets)
    writers.write_pretty(os.path.join(out_dir, "printers.json"), printers_json)
    compat_json = {
        "universal": universal,
        "byVariant": {str(k): v for k, v in sorted(by_variant.items()) if v["filament"] or v["process"]},
    }
    writers.write_pretty(os.path.join(out_dir, "compat.json"), compat_json)
    writers.write_pretty(os.path.join(out_dir, "defaults.json"), defaults)

    h = hashlib.sha256()
    for rel, fh in sorted(tree.file_hashes):
        h.update(("%s %s\n" % (rel, fh)).encode())
    counts = {k: sum(1 for r in tree.records if r.kind == k) for k in KINDS}
    manifest = {
        "format": FORMAT_VERSION,
        "orca": str(opts_file["orca_version"]),
        "sourceTreeSha256": h.hexdigest(),
        "counts": {"vendors": len(vendors), **counts, "variants": stats["variants"]},
        "files": {f: {"sha256": writers.sha256_file(os.path.join(out_dir, f)), "size": os.path.getsize(os.path.join(out_dir, f))}
                  for f in ["pack.jsonl", "presets.json", "printers.json", "compat.json", "defaults.json"]},
    }
    writers.write_pretty(os.path.join(out_dir, "manifest.json"), manifest)
    stats["manifest"] = manifest
    stats["tree"] = tree
    stats["printers"] = printers_json
    stats["presets"] = presets
    return tree, stats


def check(profiles_dir, options_path, out_dir):
    with tempfile.TemporaryDirectory() as tmp:
        fresh = os.path.join(tmp, "library")
        build(profiles_dir, options_path, fresh)
        a, b = writers.list_files(fresh), writers.list_files(out_dir) if os.path.isdir(out_dir) else []
        diffs = [f for f in sorted(set(a) | set(b)) if f not in a or f not in b or writers.sha256_file(os.path.join(fresh, f)) != writers.sha256_file(os.path.join(out_dir, f))]
        return diffs


def main(argv):
    args = [a for a in argv if not a.startswith("--")]
    if len(args) != 3:
        print(__doc__)
        return 2
    profiles_dir, options_path, out_dir = args
    try:
        if "--check" in argv:
            diffs = check(profiles_dir, options_path, out_dir)
            if diffs:
                print("library out of date, differing files: " + ", ".join(diffs))
                return 1
            print("library is up to date")
            return 0
        previous = report.load_previous(out_dir)
        tree, stats = build(profiles_dir, options_path, out_dir)
    except BuildError as e:
        print("BUILD FAILED:\n%s" % e)
        return 1
    text = report.make_report(tree, stats, previous, out_dir)
    with open(os.path.join(os.path.dirname(os.path.abspath(out_dir)), "library-report.txt"), "w", encoding="utf-8") as f:
        f.write(text)
    print(text)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
