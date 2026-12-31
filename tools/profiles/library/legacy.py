"""Orca's legacy key renames (`PrintConfigDef::handle_legacy`), applied before the unknown-key strip.

Source: native/OrcaSlicer/src/libslic3r/PrintConfig.cpp 9748-10044 (Orca 2.5.0); line numbers below are that file. Only the renames that hit real presets of the pinned tree
are ported (counts in library-report.txt); value-only rewrites run at runtime in Kotlin (`LegacyValues`). Table-driven: add a rule here
when a bump makes the report list a renamed key under "Stripped keys".

Orca semantics replicated (Config.cpp `load_from_json` ~940-1060):
- keys are visited in sorted order (nlohmann::json is a std::map), a later key overwrites an earlier one of the same new name;
  so `wall_sequence` beats `wall_infill_order`, `chamber_temperatures` beats `chamber_temperature`;
- a string value goes through `handle_legacy` with its value (value conversions apply); an array value goes through it with an EMPTY
  value string (line 1010: `value_str` is not filled yet), so only the key rename applies and value-conditioned branches take their
  "else" arm. BUT `set_deserialize` then runs `handle_legacy` again on the `,`-joined array under the (new) key (Config.cpp 606, called from
  line 1052), so value-only rewrites and the percent erase below still apply to a joined array (they never match a multi-element join
  except the erase, which tests `find("%")`);
- keys erased by Orca are absent from that preset's own keys, so the value of the parent chain / kind default wins (ERASE_IF_PERCENT).
"""


def _one_to_zero(key):
    # PrintConfig.cpp 9771-9798: the legacy default "1" meant "inherit", the *_filament_id keys use 0 for that.
    def rule(value):
        return key, "0" if value == "1" else value
    return rule


def _wall_infill_order(value):  # PrintConfig.cpp 9857-9871
    if value in ("inner wall/outer wall/infill", "infill/inner wall/outer wall"):
        return "wall_sequence", "inner wall/outer wall"
    if value in ("outer wall/inner wall/infill", "infill/outer wall/inner wall"):
        return "wall_sequence", "outer wall/inner wall"
    if value == "inner-outer-inner wall/infill":
        return "wall_sequence", "inner-outer-inner wall"
    return "wall_sequence", value


def _rotate_solid_infill(value):  # PrintConfig.cpp 9903-9909
    return "solid_infill_rotate_template", {"1": "0,90", "0": "0"}.get(value, value)


def _prime_tower_rib_wall(value):  # PrintConfig.cpp 9965-9971: "1" becomes the rib wall type, anything else is dropped
    return ("wipe_tower_wall_type", "rib") if value == "1" else ("", value)


# PrintConfig.cpp 9809-9818: old profiles expressed these as a percentage; Orca erases the key (the value then comes from the parent chain /
# the kind default). It tests the value text, so it also hits JSON arrays: `load_from_json` calls `handle_legacy` a second time through
# `set_deserialize` -> `set_deserialize_nothrow` (Config.cpp 606) with the `,`-joined array.
ERASE_IF_PERCENT = {
    "initial_layer_print_height", "initial_layer_speed", "internal_solid_infill_speed", "top_surface_speed",
    "support_interface_speed", "outer_wall_speed", "support_object_xy_distance",
}


def _rename(new):
    return lambda value: (new, value)


# old key -> rule(value string or "" for arrays) -> (new key or "" to drop, new value)
RULES = {
    "wall_infill_order": _wall_infill_order,
    "sparse_infill_filament": _one_to_zero("sparse_infill_filament_id"),
    "solid_infill_filament": _one_to_zero("internal_solid_filament_id"),
    "wall_filament": _one_to_zero("outer_wall_filament_id"),
    "rotate_solid_infill_direction": _rotate_solid_infill,
    "chamber_temperatures": _rename("chamber_temperature"),  # 9914
    "thumbnail_size": _rename("thumbnails"),  # 9916
    "sparse_infill_anchor": _rename("infill_anchor"),  # 9910
    "wipe_tower_extruder": _rename("wipe_tower_filament"),  # 9799
    "prime_tower_rib_wall": _prime_tower_rib_wall,
    "prime_tower_extra_rib_length": _rename("wipe_tower_extra_rib_length"),  # 9972
    "prime_tower_rib_width": _rename("wipe_tower_rib_width"),  # 9974
    "prime_tower_fillet_wall": _rename("wipe_tower_fillet_wall"),  # 9976
    "extruder_clearance_max_radius": _rename("extruder_clearance_radius"),  # 9978
    "machine_switch_extruder_time": _rename("machine_tool_change_time"),  # 9980
}


def apply(data, counter, dropped):
    """Returns data with legacy keys renamed (original key order kept, a renamed key sits where its old key was).

    counter[old key] counts renames that took effect; dropped[old key] counts old keys that lost against a same-named new key
    (or a later-sorting legacy key) or that Orca erases."""
    if not any(k in RULES or k in ERASE_IF_PERCENT for k in data):
        return data
    winner = {}  # new key -> source key, later in sorted order wins
    mapped = {}
    for k in sorted(data):
        if k in ERASE_IF_PERCENT:
            v = data[k]
            text = v if isinstance(v, str) else ",".join(str(x) for x in v) if isinstance(v, list) else str(v)
            if "%" in text:
                dropped[k] = dropped.get(k, 0) + 1
                continue
        if k in RULES:
            v = data[k]
            new, nv = RULES[k](v if isinstance(v, str) else "")
            if not new:
                dropped[k] = dropped.get(k, 0) + 1
                continue
            mapped[k] = (new, v if not isinstance(v, str) else nv)
        else:
            mapped[k] = (k, data[k])
        prev = winner.get(mapped[k][0])
        if prev is not None and prev in RULES:
            dropped[prev] = dropped.get(prev, 0) + 1
        winner[mapped[k][0]] = k
    out = {}
    for k in data:
        if k not in mapped:
            continue
        new, v = mapped[k]
        if winner[new] != k:
            continue
        out[new] = v
        if k in RULES:
            counter[k] = counter.get(k, 0) + 1
    # Config.cpp 1000-1004 + 1072-1075: `load_from_json` sets is_infill_first = true for a STRING wall_infill_order that starts with "infill/", after
    # all keys of the file were read (so it also wins over an explicit is_infill_first of the same file).
    if data.get("wall_infill_order") in ("infill/outer wall/inner wall", "infill/inner wall/outer wall"):
        out["is_infill_first"] = "1"
        counter["wall_infill_order (also sets is_infill_first)"] = counter.get("wall_infill_order (also sets is_infill_first)", 0) + 1
    return out
