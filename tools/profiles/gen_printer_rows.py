#!/usr/bin/env python3
"""Generates shared/.../settings/printer/PrinterGenerated.kt: the extra Advanced rows of the printer editor and the help text of
every printer option.

Input: tools/profiles/generated/options.json (labels, tooltips, units, ranges, enums, types) and layout.json (Orca's own printer
pages: extract_layout.py). The curated rows (PrinterSchema.kt, custom labels / codecs / rules) win: PrinterSchema skips a generated
row whose key it already has. Usage (repo root): python3 -I tools/profiles/gen_printer_rows.py
Deterministic; fails on a type it cannot render."""
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
GEN = os.path.join(ROOT, "tools/profiles/generated")
DST = os.path.join(ROOT, "shared/src/commonMain/kotlin/de/crysxd/pocketknife/settings/printer/PrinterGenerated.kt")

# Orca printer page -> our tab id. "Multimaterial" (multi-extruder / multi-material / IDEX) is not shown.
PAGE_TO_TAB = {
    "Basic information": "basic",
    "Extruder": "extruder",
    "Motion ability": "motion",
    "Machine G-code": "gcode",
    "Notes": "notes",
}

# Keys Orca shows that a single-extruder phone slicer does not offer. Reason per key.
EXCLUDE = {
    # multi extruder / multi material / tool changers
    "parallel_printheads_count": "multi printhead",
    "bed_exclude_volumes": "toolhead collision volumes (multi extruder)",
    "bed_exclude_volume_mode": "toolhead collision volumes (multi extruder)",
    "extruder_printable_height": "per extruder limits (multi extruder)",
    "extruder_printable_area": "per extruder limits (multi extruder)",
    "extruder_bed_exclude_volumes": "per extruder limits (multi extruder)",
    "extruder_offset": "multi extruder",
    "nozzle_volume": "multi nozzle (Bambu H2D)",
    "retract_length_toolchange": "tool change",
    "retract_restart_extra_toolchange": "tool change",
    "long_retractions_when_cut": "filament cut (multi extruder)",
    "retraction_distances_when_cut": "filament cut (multi extruder)",
    # print host / network / cloud
    "bbl_use_printhost": "print host",
    "printer_agent": "network agent",
    "use_3mf": "upload as 3MF (print host)",
    "printer_plugin_config_overrides": "Orca plugin system",
    # ignored by the engine here
    "support_multi_bed_types": "Orca GUI only",
    "best_object_pos": "Orca GUI only (arrange)",
    "preferred_orientation": "Orca GUI only (auto orient)",
    "pellet_modded_printer": "no engine use",
    "support_chamber_temp_control": "no engine use",
    "cooling_filter_enabled": "no engine use",
}

# Edited by special widgets in PrinterSchema (area codecs); never generated.
CURATED_ONLY = {"printable_area", "bed_exclude_area"}

# extract_layout.py attaches an option to the last optgroup created in the source; these are appended through an earlier `optgroup`
# variable in TabPrinter::build_fff (after the belt / machine frame groups were created) and belong to "Advanced".
GROUP_OVERRIDE = {
    "thumbnails": "Advanced",
    "use_relative_e_distances": "Advanced",
    "use_firmware_retraction": "Advanced",
    "time_cost": "Advanced",
    "build_plate_tilt_x": "Advanced",
    "build_plate_tilt_y": "Advanced",
}

LABELS = {
    "fan_speedup_time": "Fan speed-up time",
    "fan_speedup_overhangs": "Fan speed-up only on overhangs",
    "min_resonance_avoidance_speed": "Min resonance avoidance speed",
    "max_resonance_avoidance_speed": "Max resonance avoidance speed",
    "input_shaping_freq_x": "Input shaping frequency X",
    "input_shaping_freq_y": "Input shaping frequency Y",
    "input_shaping_damp_x": "Input shaping damping X",
    "input_shaping_damp_y": "Input shaping damping Y",
    "extruder_clearance_radius": "Extruder clearance radius",
    "extruder_clearance_dist_to_rod": "Extruder clearance distance to rod",
    "extruder_clearance_height_to_rod": "Extruder clearance height to rod",
    "extruder_clearance_height_to_lid": "Extruder clearance height to lid",
    "bed_mesh_probe_distance": "Probe point distance",
}

# key -> "otherKey=raw": the row is enabled while the other option has this raw value (Orca's toggle_options).
ENABLED_WHEN = {
    "input_shaping_type": "input_shaping_emit=1",
    "input_shaping_freq_x": "input_shaping_emit=1",
    "input_shaping_freq_y": "input_shaping_emit=1",
    "input_shaping_damp_x": "input_shaping_emit=1",
    "input_shaping_damp_y": "input_shaping_emit=1",
    "min_resonance_avoidance_speed": "resonance_avoidance=1",
    "max_resonance_avoidance_speed": "resonance_avoidance=1",
    "belt_printer_infinite_y": "belt_printer=1",
    "belt_slice_rotation_angle": "belt_printer=1",
    "belt_support_floor_offset": "belt_printer=1",
    "belt_frame_tilt_angle": "belt_frame_tilt_decouple=1",
}

# String options edited as one line of text (not the G-code editor). Rendered by PrinterSchema's "Text" kind.
TEXT_KEYS = {"thumbnails"}

KOTLIN_KIND = {
    "float": "Number", "floats": "Number", "int": "Number", "ints": "Number", "bool": "Toggle", "bools": "Toggle",
    "enum": "Pick", "enums": "Pick", "string": "Gcode", "point": "Point",
}


def q(s):
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"').replace("$", "\\$").replace("\n", "\\n") + '"'


def clean(text):
    # Copy rule: no em dashes in user facing text.
    return re.sub(r"\s*\u2014\s*", "; ", text).strip()


def slug(title):
    return re.sub(r"[^a-z0-9]+", "_", title.lower()).strip("_")


def num(v):
    return "null" if v is None else repr(float(v))


def main():
    opts = json.load(open(os.path.join(GEN, "options.json")))
    layout = json.load(open(os.path.join(GEN, "layout.json")))["printer"]
    options = opts["options"]
    printer_keys = set(opts["printer_keys"])
    rows = []
    seen = set()
    for page in layout:
        tab = PAGE_TO_TAB.get(page["title"])
        if tab is None:
            continue
        for group in page["groups"]:
            for o in group["options"]:
                key = o["key"]
                d = options[key]
                if key in EXCLUDE or key in CURATED_ONLY or key in seen or key not in printer_keys:
                    continue
                if d["mode"] == "develop":  # Orca hides these unless its developer mode is on
                    continue
                if d["type"] not in KOTLIN_KIND:
                    sys.exit("printer option %s has type %s, which the generator cannot render" % (key, d["type"]))
                seen.add(key)
                title = GROUP_OVERRIDE.get(key) or group["title"] or page["title"]
                rows.append((tab, slug(title), title, key, d))
    out = []
    w = out.append
    w("// GENERATED by tools/profiles/gen_printer_rows.py, do not edit.")
    w("// Source: tools/profiles/generated/options.json + layout.json (Orca %s)." % opts.get("orca_version", "?"))
    w("package de.crysxd.pocketknife.settings.printer")
    w("")
    w("/** One extra printer option Orca shows on its printer pages (Advanced only); curated rows win (PrinterSchema). */")
    w("internal class GeneratedRow(")
    w("    val key: String,")
    w("    val kind: String,")
    w("    val tab: String,")
    w("    val groupId: String,")
    w("    val groupTitle: String,")
    w("    val label: String,")
    w("    val unit: String,")
    w("    val min: Double?,")
    w("    val max: Double?,")
    w("    val decimals: Int,")
    w("    val vector: Boolean,")
    w("    val default: String,")
    w("    val enumIds: List<String>,")
    w("    val enumLabels: List<String>,")
    w("    val enabledWhen: String?,")
    w(")")
    w("")
    w("/** Orca tooltip and raw default of a printer option (shown by the info button of a row). */")
    w("internal class GeneratedHelp(val text: String, val default: String)")
    w("")
    w("internal object PrinterGenerated {")
    w("    val rows: List<GeneratedRow> = listOf(")
    for tab, gid, title, key, d in rows:
        kind = "Text" if key in TEXT_KEYS else KOTLIN_KIND[d["type"]]
        label = LABELS.get(key) or d["label"] or d["full_label"] or key
        vector = d["type"].endswith("s") and d["type"] not in ("string",)
        default = d["default"].split(",")[0] if vector else d["default"]
        ids = d.get("enum_values", [])
        labels = d.get("enum_labels", ids)
        if kind == "Pick" and len(ids) != len(labels):
            sys.exit("enum %s: %d values, %d labels" % (key, len(ids), len(labels)))
        decimals = 0 if d["type"] in ("int", "ints") else 2
        w("        GeneratedRow(")
        w("            key = %s, kind = %s, tab = %s, groupId = %s, groupTitle = %s, label = %s," % (q(key), q(kind), q(tab), q("%s.%s" % (tab, gid)), q(title), q(label)))
        w("            unit = %s, min = %s, max = %s, decimals = %d, vector = %s, default = %s," % (q(d["sidetext"]), num(d.get("min")), num(d.get("max")), decimals, "true" if vector else "false", q(default)))
        w("            enumIds = listOf(%s), enumLabels = listOf(%s), enabledWhen = %s," % (", ".join(q(i) for i in ids), ", ".join(q(clean(l)) for l in labels), q(ENABLED_WHEN[key]) if key in ENABLED_WHEN else "null"))
        w("        ),")
    w("    )")
    w("")
    w("    /** Tooltip + default of every printer option with a tooltip (curated and generated rows). */")
    w("    val help: Map<String, GeneratedHelp> = mapOf(")
    for key in sorted(printer_keys):
        d = options.get(key)
        if d and d["tooltip"]:
            vector = d["type"].endswith("s") and d["type"] != "string"
            default = d["default"].split(",")[0] if vector else d["default"]
            w("        %s to GeneratedHelp(text = %s, default = %s)," % (q(key), q(clean(d["tooltip"])), q(default)))
    w("    )")
    w("}")
    with open(DST, "w") as f:
        f.write("\n".join(out) + "\n")
    print("wrote %s (%d rows)" % (os.path.relpath(DST, ROOT), len(rows)))
    for tab, gid, title, key, d in rows:
        print("  %-8s %-26s %-34s %s" % (tab, title, key, d["type"]))


main()
