"""printers.json (AC1): vendor > model > variant with everything the add flow needs, flattened at build time."""
from flatten import Flattener, as_list
from tree import BuildError

BBL_VENDOR = "BBL"


def _num(s):
    f = float(s)
    return int(f) if f == int(f) else f


def parse_points(v):
    pts = []
    for item in as_list(v):
        for p in item.split(","):  # defaults hold one comma separated string, presets a list
            p = p.strip()
            if not p:
                continue
            x, y = p.lower().split("x")
            pts.append([_num(x), _num(y)])
    return pts


def plate_rule(options):
    """Plate ids = values of the curr_bed_type enum (Orca order). Orca's combo skips the ones in the model's
    not_support_bed_type. Orca compares that list with enum *labels* (a bug for 'Smooth Cool Plate' etc.), we match
    values and labels so the intent of the profile authors holds."""
    d = options["curr_bed_type"]
    return list(d["enum_values"]), list(d["enum_labels"])


def build_printers(tree, defaults, options, stats):
    flat = Flattener(defaults)
    values, labels = plate_rule(options)
    label_to_value = dict(zip(labels, values))
    models = {(r.vendor, r.name): r for r in tree.records if r.kind == "model"}
    variants_of = {}
    for v in tree.records:
        if v.kind != "machine" or not v.instantiable:
            continue
        pm = flat.get(v, "printer_model", "")
        m = models.get((v.vendor, pm))
        if m is None:
            tree.errors.append("machine variant %s/%s: printer_model %r is no model of its vendor" % (v.vendor, v.name, pm))
            continue
        variants_of.setdefault(m.index, []).append(v)

    vendors = {}
    stats["variants"] = 0
    stats["models_without_variants"] = []
    for m in sorted(models.values(), key=lambda r: (r.vendor, r.name)):
        vs = variants_of.get(m.index, [])
        if not vs:
            stats["models_without_variants"].append("%s/%s" % (m.vendor, m.name))
            continue
        not_supported = set()
        for n in str(m.data.get("not_support_bed_type", "")).split(";"):
            n = n.strip()
            if n in values:
                not_supported.add(n)
            elif n in label_to_value:
                not_supported.add(label_to_value[n])
            elif n:
                stats.setdefault("unmatched_plate_names", []).append("%s/%s: %r" % (m.vendor, m.name, n))
        plates = [p for p in values if p not in not_supported]
        out_variants = []
        for v in sorted(vs, key=lambda r: r.name):
            noz = as_list(flat.get(v, "nozzle_diameter", ""))
            ntype = as_list(flat.get(v, "nozzle_type", ""))
            multi = v.vendor == BBL_VENDOR or str(flat.get(v, "support_multi_bed_types", "0")) in ("1", "true")
            raw_default = str(flat.get(v, "default_bed_type", "")).strip() or str(m.data.get("default_bed_type", "")).strip()
            default = _default_plate(raw_default, values, m, v)
            if default not in plates:
                default = plates[0]
            stats["variants"] += 1
            out_variants.append({
                "record": v.index, "name": v.name,
                "nozzle": noz[0] if noz else "",
                "nozzleType": ntype[0] if ntype else "",
                "bed": {"area": parse_points(flat.get(v, "printable_area")), "maxHeight": _num(flat.get(v, "printable_height"))},
                "flavor": str(flat.get(v, "gcode_flavor", "")),
                "multiPlate": multi,
                "plates": plates, "defaultPlate": default,
                "defaultFilament": as_list(flat.get(v, "default_filament_profile", [])),
                "defaultPrint": str(flat.get(v, "default_print_profile", "")),
            })
        vendors.setdefault(m.vendor, []).append({
            "name": m.name, "family": str(m.data.get("family", "")), "modelId": str(m.data.get("model_id", "")),
            "record": m.index, "variants": out_variants})
    return {"vendors": [{"name": k, "display": tree.vendors[k], "models": vendors[k]} for k in sorted(vendors)]}


def _default_plate(raw, values, model, variant):
    """Orca Preset::get_default_bed_type: string value, or legacy 1-based BedType number, else High Temp Plate."""
    if raw in values:
        return raw
    if raw.isdigit() and 1 <= int(raw) <= len(values):
        return values[int(raw) - 1]
    # Orca fallback: Cool Plate for three Bambu model ids, else btPEI which is the "High Temp Plate" value.
    if str(model.data.get("model_id", "")) in ("BL-P001", "BL-P002", "C13"):
        return "Cool Plate"
    return "High Temp Plate"
