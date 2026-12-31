#!/usr/bin/env python3
"""Generates shared/.../settings/print/PrintGenerated.kt: the print schema (every option of Orca's Quality / Strength / Speed /
Support / Others pages) from generated/options.json (definitions), generated/layout.json (page / group / order) and
curation/print.toml (Simple / Advanced / hidden, labels, ranges, help overrides).

Usage (repo root):  python3 -I tools/profiles/gen_print_schema.py [--check]
  --check   writes nothing; exits 1 when the committed PrintGenerated.kt differs from what would be generated.
Deterministic. Fails (exit 1, message) on: an option type it cannot render, a curated key that is not on a print page / not in
options.json, an unknown curation field or view, `hidden` without `reason`, a missing label, an em dash in curated text,
duplicate group ids, an enum without values.

Conditions (visibleWhen, enabledWhen), disabled hints, warnings, G-code chips are Kotlin (PrintCuration.kt); every generated row asks
PrintCuration by option key.
"""
import json
import os
import re
import sys
import tomllib

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
GEN = os.path.join(ROOT, "tools/profiles/generated")
CURATION = os.path.join(ROOT, "tools/profiles/curation/print.toml")
OBJECT_KEYS = os.path.join(GEN, "object_keys.json")
DST = os.path.join(ROOT, "shared/src/commonMain/kotlin/de/crysxd/pocketknife/settings/print/PrintGenerated.kt")

# Orca page title -> our section id. "Multimaterial" (multi filament) is not shown (options pass through).
PAGE_TO_TAB = {"Quality": "quality", "Strength": "strength", "Speed": "speed", "Support": "support", "Others": "others"}
SKIPPED_PAGE = "Multimaterial"

CURATION_FIELDS = {"view", "label", "min", "max", "decimals", "help", "reason"}
VIEWS = {"simple", "advanced", "hidden"}
# options.json type -> (Kotlin helper, vector?). Anything else is a generator error.
VECTOR_TYPES = {"floats", "bools", "floatsOrPercents"}
RENDERABLE = {"float", "floats", "int", "bool", "bools", "enum", "percent", "floatOrPercent", "floatsOrPercents", "string", "strings"}


class GenError(Exception):
    pass


def q(s):
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"').replace("$", "\\$").replace("\n", "\\n").replace("\r", "") + '"'


def clean(text):
    """Copy rule: no em dashes in user facing text."""
    return re.sub(r"\s*\u2014\s*", "; ", text).strip()


def slug(title):
    return re.sub(r"[^a-z0-9]+", "_", title.lower()).strip("_")


def camel(s):
    parts = slug(s).split("_")
    return parts[0] + "".join(p.capitalize() for p in parts[1:])


def decimals_of(x):
    t = ("%.6f" % x).rstrip("0")
    return len(t.split(".")[1]) if "." in t else 0


def rnd(x):
    """Orca stores ranges as float32 (0.004999999888 for 0.005)."""
    return round(float(x), 6)


def num(x):
    return "null" if x is None else repr(float(x))


def first(d, raw):
    return raw.split(",")[0] if d["type"] in VECTOR_TYPES else raw


def parse_default(raw, kind):
    """(value, percent) of a raw default like '0.2', '15%', '400%'."""
    raw = raw.strip()
    percent = raw.endswith("%")
    try:
        return float(raw[:-1] if percent else raw), percent
    except ValueError:
        raise GenError("default %r of a %s option is not a number" % (raw, kind))


def unit_of(d):
    side = d["sidetext"]
    if side.endswith(" or %"):
        side = side[: -len(" or %")]
    return side


def load_curation(path_or_text, text=False):
    data = tomllib.loads(path_or_text) if text else tomllib.load(open(path_or_text, "rb"))
    for key, entry in data.items():
        if not isinstance(entry, dict):
            raise GenError("curation %s: expected a table" % key)
        unknown = set(entry) - CURATION_FIELDS
        if unknown:
            raise GenError("curation %s: unknown field(s) %s" % (key, sorted(unknown)))
        if "view" in entry and entry["view"] not in VIEWS:
            raise GenError("curation %s: view %r (use simple / advanced / hidden)" % (key, entry["view"]))
        if entry.get("view") == "hidden" and not str(entry.get("reason", "")).strip():
            raise GenError("curation %s: hidden needs a reason" % key)
        for f in ("label", "help", "reason"):
            if "\u2014" in str(entry.get(f, "")):
                raise GenError("curation %s: em dash in %s (use ';')" % (key, f))
    return data


def generate(opts, layout, curation, object_keys=()):
    """Returns (kotlin source, stats dict). Pure: used by the tool test with synthetic inputs.
    object_keys: the engine's per-object option keys (generated/object_keys.json, extract_object_keys.py)."""
    object_keys = set(object_keys)
    options = opts["options"]
    pages = layout["print"]
    page_keys = {}
    multimaterial = []
    for page in pages:
        keys = [o["key"] for g in page["groups"] for o in g["options"]]
        if page["title"] == SKIPPED_PAGE:
            multimaterial = keys
        elif page["title"] in PAGE_TO_TAB:
            page_keys[PAGE_TO_TAB[page["title"]]] = keys
    on_pages = {k for ks in page_keys.values() for k in ks}
    for key in curation:
        if key not in options:
            raise GenError("curated key %s is not in options.json" % key)
        if key not in on_pages:
            raise GenError("curated key %s is not on a print page (Quality / Strength / Speed / Support / Others)" % key)

    hidden = {}
    sections = []  # (tab id, title, [(group id, group title, [row])])
    helps = {}  # tab -> [(key, text, default)]
    stats = {"fields": {}, "simple": {}}
    group_ids = set()
    for page in pages:
        tab = PAGE_TO_TAB.get(page["title"])
        if tab is None:
            continue
        groups = []
        helps[tab] = []
        for group in page["groups"]:
            rows = []
            for o in group["options"]:
                key = o["key"]
                d = options[key]
                cur = curation.get(key, {})
                if d["type"] not in RENDERABLE:
                    raise GenError("option %s has type %s, which the generator cannot render" % (key, d["type"]))
                view = cur.get("view") or {"simple": "simple", "advanced": "advanced", "expert": "advanced", "develop": "hidden"}.get(d["mode"])
                if view is None:
                    raise GenError("option %s has Orca mode %r" % (key, d["mode"]))
                if view == "hidden":
                    hidden[key] = cur.get("reason") or "Orca mode %s" % d["mode"]
                    continue
                label = clean(cur.get("label") or d["label"] or d["full_label"] or "")
                if not label:
                    raise GenError("option %s has no label (add one to print.toml)" % key)
                text = clean(cur["help"]) if "help" in cur else clean(d["tooltip"])
                if text:
                    helps[tab].append((key, text, first(d, d["default"])))
                rows.append((key, d, cur, label, view))
            if rows:
                gid = "%s.%s" % (tab, slug(group["title"] or page["title"]))
                if gid in group_ids:
                    raise GenError("duplicate group id %s" % gid)
                group_ids.add(gid)
                groups.append((gid, group["title"] or page["title"], rows))
        sections.append((tab, page["title"], groups))
        stats["fields"][tab] = sum(len(r) for _, _, r in groups)
        stats["simple"][tab] = sum(1 for _, _, rows in groups for r in rows if r[4] == "simple")
    stats["hidden"] = len(hidden)

    out = []
    w = out.append
    w("// GENERATED by tools/profiles/gen_print_schema.py, do not edit.")
    w("// Source: tools/profiles/generated/options.json + layout.json (Orca %s) + tools/profiles/curation/print.toml." % opts.get("orca_version", "?"))
    w("package de.crysxd.pocketknife.settings.print")
    w("")
    w("import de.crysxd.pocketknife.settings.schema.Codec")
    w("import de.crysxd.pocketknife.settings.schema.EnumPick")
    w("import de.crysxd.pocketknife.settings.schema.FieldScope")
    w("import de.crysxd.pocketknife.settings.schema.FloatOrPercent")
    w("import de.crysxd.pocketknife.settings.schema.GroupBuilder")
    w("import de.crysxd.pocketknife.settings.schema.Help")
    w("import de.crysxd.pocketknife.settings.schema.OrcaType")
    w("import de.crysxd.pocketknife.settings.schema.Option")
    w("import de.crysxd.pocketknife.settings.schema.Percent")
    w("import de.crysxd.pocketknife.settings.schema.Scalar")
    w("import de.crysxd.pocketknife.settings.schema.StringsItem")
    w("import de.crysxd.pocketknife.settings.schema.TabBuilder")
    w("import de.crysxd.pocketknife.settings.schema.Value")
    w("import de.crysxd.pocketknife.settings.schema.VectorItem")
    w("import de.crysxd.pocketknife.settings.schema.View")
    w("")
    w("// Codec and row shorthands; every row asks PrintCuration (hand written) for its dependency rule, hint and G-code chips.")
    w("private fun flt(d: Double) = Scalar(type = OrcaType.Float, default = Value.Num(d))")
    w("private fun int(d: Double) = Scalar(type = OrcaType.Int, default = Value.Num(d))")
    w("private fun bln(d: Boolean) = Scalar(type = OrcaType.Bool, default = Value.Flag(d))")
    w("private fun str(d: String) = Scalar(type = OrcaType.String, default = Value.Text(d))")
    w("private fun strs(d: String) = StringsItem(index = 0, inner = Scalar(type = OrcaType.Strings, default = Value.Text(d)))")
    w("private fun pct(d: Double) = Percent(default = Value.Measure(v = d, percent = true))")
    w("private fun fop(over: String?, d: Double, percent: Boolean) = FloatOrPercent(ratioOver = over, default = Value.Measure(v = d, percent = percent))")
    w("private fun enm(ids: List<String>, d: String) = EnumPick(values = ids.toSet(), default = Value.Choice(d))")
    w("/** Variant vector (one item per printer variant): reads item 0, an edit writes every item. */")
    w("private fun vec(inner: Codec) = VectorItem(index = 0, inner = inner, fill = true)")
    w("private fun vflt(d: Double) = vec(Scalar(type = OrcaType.Floats, default = Value.Num(d)))")
    w("private fun vbln(d: Boolean) = vec(Scalar(type = OrcaType.Bools, default = Value.Flag(d)))")
    w("private fun vfop(over: String?, d: Double, percent: Boolean) = vec(fop(over, d, percent))")
    w("")
    w("private fun v(simple: Boolean) = if (simple) View.Simple else View.Advanced")
    w("")
    w("private fun FieldScope.num(key: String, label: String, codec: Codec, unit: String, min: Double?, max: Double?, decimals: Int, simple: Boolean) =")
    w("    number(id = key, key = key, label = label, codec = codec, unit = unit, min = min, max = max, decimals = decimals, view = v(simple),")
    w("        visibleWhen = PrintCuration.visibleWhen(key), enabledWhen = PrintCuration.enabledWhen(key), disabledHint = PrintCuration.hint(key))")
    w("")
    w("private fun FieldScope.tog(key: String, label: String, codec: Codec, simple: Boolean) =")
    w("    toggle(id = key, key = key, label = label, codec = codec, view = v(simple),")
    w("        visibleWhen = PrintCuration.visibleWhen(key), enabledWhen = PrintCuration.enabledWhen(key), disabledHint = PrintCuration.hint(key))")
    w("")
    w("private fun FieldScope.pck(key: String, label: String, codec: Codec, ids: List<String>, labels: List<String>, simple: Boolean) =")
    w("    pick(id = key, key = key, label = label, codec = codec, options = ids.indices.map { Option(id = ids[it], label = labels[it], description = PrintCuration.optionNote(key, ids[it]), enabled = PrintCuration.optionEnabled(key, ids[it])) },")
    w("        view = v(simple), visibleWhen = PrintCuration.visibleWhen(key), enabledWhen = PrintCuration.enabledWhen(key), disabledHint = PrintCuration.hint(key))")
    w("")
    w("private fun FieldScope.txt(key: String, label: String, codec: Codec, simple: Boolean) =")
    w("    text(id = key, key = key, label = label, codec = codec, view = v(simple),")
    w("        visibleWhen = PrintCuration.visibleWhen(key), enabledWhen = PrintCuration.enabledWhen(key), disabledHint = PrintCuration.hint(key))")
    w("")
    w("private fun FieldScope.cod(key: String, label: String, codec: Codec, simple: Boolean) =")
    w("    gcode(id = key, key = key, label = label, codec = codec, placeholders = PrintCuration.placeholders(key), infoGroupsId = PrintCuration.infoGroups(key),")
    w("        view = v(simple), visibleWhen = PrintCuration.visibleWhen(key), enabledWhen = PrintCuration.enabledWhen(key), disabledHint = PrintCuration.hint(key))")
    w("")
    w("/** The print schema of Orca %s: one function per section, one per group (JVM method size). */" % opts.get("orca_version", "?"))
    w("internal object PrintGenerated {")
    w("    /** Section id to title, in Orca's page order. */")
    w("    val sectionTitles: Map<String, String> = linkedMapOf(")
    for tab, title, _ in sections:
        w("        %s to %s," % (q(tab), q(title)))
    w("    )")
    w("")
    for tab, title, groups in sections:
        w("    /** Section %s: %d groups. */" % (title, len(groups)))
        w("    fun %s(t: TabBuilder) {" % tab)
        for i, (gid, gtitle, rows) in enumerate(groups):
            w("        t.group(id = %s, title = %s) { %s%d() }" % (q(gid), q(gtitle), tab, i))
        w("    }")
        w("")
    for tab, title, groups in sections:
        for i, (gid, gtitle, rows) in enumerate(groups):
            w("    private fun GroupBuilder.%s%d() {" % (tab, i))
            for key, d, cur, label, view in rows:
                emit_row(w, key, d, cur, label, view == "simple")
            w("    }")
            w("")
    w("    /** Orca tooltip (curated override wins) and raw default of every shown option with a tooltip. */")
    w("    val help: Map<String, Help> by lazy {")
    w("        val m = HashMap<String, Help>(%d)" % (2 * sum(len(v) for v in helps.values())))
    for tab in helps:
        w("        help%s(m)" % tab.capitalize())
    w("        m")
    w("    }")
    w("")
    for tab, items in helps.items():
        w("    private fun help%s(m: MutableMap<String, Help>) {" % tab.capitalize())
        for key, text, default in items:
            w("        m[%s] = Help(text = %s, defaultRaw = %s)" % (q(key), q(text), q(default)))
        w("    }")
        w("")
    w("    /** Every option of Orca's five print pages, in page order (including hidden ones). */")
    w("    val pageKeys: Map<String, List<String>> by lazy {")
    w("        linkedMapOf(")
    for tab, keys in page_keys.items():
        w("            %s to listOf(%s)," % (q(tab), ", ".join(q(k) for k in keys)))
    w("        )")
    w("    }")
    w("")
    w("    /** Keys of Orca's Multimaterial page: not shown, pass through unchanged. */")
    w("    val multimaterialKeys: List<String> = listOf(%s)" % ", ".join(q(k) for k in multimaterial))
    w("")
    w("    /** Page options that are not in the schema, with the reason (curation `reason`, or Orca's develop mode). */")
    w("    val hidden: Map<String, String> = linkedMapOf(")
    for key in sorted(hidden):
        w("        %s to %s," % (q(key), q(clean(hidden[key]))))
    w("    )")
    w("")
    shown_object = sorted(key for _, _, groups in sections for _, _, rows in groups for key, *_ in rows if key in object_keys)
    stats["perObject"] = len(shown_object)
    stats["objectKeys"] = len(object_keys)
    w("    /** Every option the engine accepts per object (Orca PrintObjectConfig + PrintRegionConfig, tools/profiles/extract_object_keys.py). */")
    w("    val objectKeys: Set<String> = setOf(%s)" % ", ".join(q(k) for k in sorted(object_keys)))
    w("")
    w("    /** Rows of the schema that are per-object options: what Model settings shows (Simple / Advanced as in the print schema). */")
    w("    val perObjectKeys: Set<String> = setOf(%s)" % ", ".join(q(k) for k in shown_object))
    w("")
    w("    /** Keys with an entry in print.toml (the schema test checks they exist). */")
    w("    val curatedKeys: Set<String> = setOf(%s)" % ", ".join(q(k) for k in sorted(curation)))
    w("}")
    return "\n".join(out) + "\n", stats


def emit_row(w, key, d, cur, label, simple):
    t = d["type"]
    s = "true" if simple else "false"
    unit = unit_of(d)
    lo = rnd(cur["min"]) if "min" in cur else (rnd(d["min"]) if d.get("min") is not None else None)
    hi = rnd(cur["max"]) if "max" in cur else (rnd(d["max"]) if d.get("max") is not None else None)
    default_raw = first(d, d["default"])
    if t in ("float", "floats", "floatOrPercent", "floatsOrPercents", "percent"):
        value, is_pct = parse_default(default_raw, t)
        if "decimals" in cur:
            dec = int(cur["decimals"])
        else:
            dec = max([decimals_of(value)] + [decimals_of(x) for x in (lo, hi) if x is not None])
            dec = min(dec, 4)
            dec = max(dec, 1 if t == "percent" else 2)
        if lo is not None and hi is not None and lo > hi:
            raise GenError("option %s: min %s > max %s" % (key, lo, hi))
    if t == "float":
        w("        num(%s, %s, flt(%r), %s, %s, %s, %d, %s)" % (q(key), q(label), value, q(unit), num(lo), num(hi), dec, s))
    elif t == "floats":
        w("        num(%s, %s, vflt(%r), %s, %s, %s, %d, %s)" % (q(key), q(label), value, q(unit), num(lo), num(hi), dec, s))
    elif t == "int":
        value, _ = parse_default(default_raw, t)
        dec = int(cur.get("decimals", 0))
        w("        num(%s, %s, int(%r), %s, %s, %s, %d, %s)" % (q(key), q(label), value, q(unit), num(lo), num(hi), dec, s))
    elif t == "percent":
        w("        num(%s, %s, pct(%r), %s, %s, %s, %d, %s)" % (q(key), q(label), value, q("%"), num(lo), num(hi), dec, s))
    elif t in ("floatOrPercent", "floatsOrPercents"):
        over = d["ratio_over"] or None
        fn = "fop" if t == "floatOrPercent" else "vfop"
        w("        num(%s, %s, %s(%s, %r, %s), %s, %s, %s, %d, %s)" % (
            q(key), q(label), fn, q(over) if over else "null", value, "true" if is_pct else "false", q(unit), num(lo), num(hi), dec, s))
    elif t in ("bool", "bools"):
        fn = "bln" if t == "bool" else "vbln"
        flag = default_raw.strip()
        if flag not in ("0", "1"):
            raise GenError("bool %s: default %r is not 0 or 1" % (key, default_raw))
        w("        tog(%s, %s, %s(%s), %s)" % (q(key), q(label), fn, "true" if flag == "1" else "false", s))
    elif t == "enum":
        ids = d.get("enum_values") or []
        labels = d.get("enum_labels") or ids
        if not ids:
            raise GenError("enum %s has no values" % key)
        if len(ids) != len(labels):
            raise GenError("enum %s: %d values, %d labels" % (key, len(ids), len(labels)))
        if default_raw not in ids:
            raise GenError("enum %s: default %r is not one of %s" % (key, default_raw, ids))
        default = default_raw
        id_list = "listOf(%s)" % ", ".join(q(i) for i in ids)
        w("        pck(%s, %s, enm(%s, %s), %s, listOf(%s), %s)" % (
            q(key), q(label), id_list, q(default), id_list, ", ".join(q(clean(l)) for l in labels), s))
    elif t == "string":
        if d["multiline"]:  # notes, extrusion role G-code: the G-code editor (several lines)
            w("        cod(%s, %s, str(%s), %s)" % (q(key), q(label), q(d["default"]), s))
        else:
            w("        txt(%s, %s, str(%s), %s)" % (q(key), q(label), q(d["default"]), s))
    elif t == "strings":
        w("        txt(%s, %s, strs(%s), %s)" % (q(key), q(label), q(d["default"]), s))
    else:
        raise GenError("unhandled type %s for %s" % (t, key))


def main(argv):
    check = "--check" in argv
    with open(os.path.join(GEN, "options.json")) as f:
        opts = json.load(f)
    with open(os.path.join(GEN, "layout.json")) as f:
        layout = json.load(f)
    try:
        curation = load_curation(CURATION)
        with open(OBJECT_KEYS) as f:
            object_keys = json.load(f)["keys"]
        source, stats = generate(opts, layout, curation, object_keys)
    except GenError as e:
        print("gen_print_schema: %s" % e, file=sys.stderr)
        return 1
    if check:
        current = ""
        if os.path.exists(DST):
            with open(DST) as f:
                current = f.read()
        if current != source:
            print("gen_print_schema: %s is out of date; run python3 -I tools/profiles/gen_print_schema.py" % os.path.relpath(DST, ROOT), file=sys.stderr)
            return 1
        print("up to date")
        return 0
    os.makedirs(os.path.dirname(DST), exist_ok=True)
    with open(DST, "w") as f:
        f.write(source)
    print("wrote %s" % os.path.relpath(DST, ROOT))
    print("fields per section:", stats["fields"], "total", sum(stats["fields"].values()))
    print("simple per section:", stats["simple"], "total", sum(stats["simple"].values()))
    print("hidden:", stats["hidden"])
    print("per-object rows:", stats["perObject"], "of", stats["objectKeys"], "engine per-object keys")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
