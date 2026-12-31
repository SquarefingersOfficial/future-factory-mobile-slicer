"""Build-time guards for Orca flattening semantics that the Kotlin Flattener (shared/.../profiles/library/Flattener.kt) does NOT replicate
because no preset of the pinned tree needs them. If a bump makes one appear the build fails and the Flattener must
learn the case (extend `pk_dump_presets` fixtures first, see tools/profiles/README.md).

F4 `include`: Orca layers an included preset's RESOLVED config diffed against the kind default (PresetBundle.cpp resolve_vendor_preset
   ~7843-7847 and ~7962-7967: `out.included->apply_only(out.config, out.config.diff(default))`), and only when it is `instantiation: false`
   (an instantiable include is "can not find include" and skipped). The Flattener applies the include's own keys. Identical as long as an
   include (a) is not instantiable, (b) has no parent and no includes of its own, (c) has no value equal to the kind default that would,
   under Orca, not overwrite a different value set earlier by the parent chain / an earlier include.
F5 nil vectors: `extend_default_config_length` refills an all-nil (or empty) variant vector that is not a filament override key from
   the *parent's* resolved config for inheriting presets (default_config = parent, ~7795-7806); the Flattener refills from the kind default.
   Identical as long as no ancestor / include sets that key to a different value.
"""
import os
import re

VARIANT_KEYS_KT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", "shared", "src", "commonMain", "kotlin", "de",
                               "crysxd", "pocketknife", "profiles", "library", "VariantKeys.kt")
SKIP = {"type", "name", "from", "setting_id", "instantiation", "filament_id", "renamed_from", "description", "include", "inherits"}


def _norm(v):
    if isinstance(v, list):
        return [_norm(x) for x in v]
    try:
        return float(str(v).rstrip("%"))
    except ValueError:
        return str(v)


def _equals_default(v, default):
    if default is None:
        return False
    if isinstance(v, list):
        return _norm(v) == _norm(str(default).split(","))
    return _norm(v) == _norm(default)


def _chain(rec):
    out = []
    while rec is not None:
        out.append(rec)
        rec = rec.parent
    return list(reversed(out))  # root first


def _set_before(rec, key, stop_include=None):
    """Value of `key` set by the parent chain (with its includes) and the earlier includes of rec, before rec's own keys; None if unset."""
    val = None
    for r in _chain(rec.parent) if rec.parent else []:
        for inc in r.includes:
            if key in inc.data:
                val = inc.data[key]
        if key in r.data:
            val = r.data[key]
    for inc in rec.includes:
        if inc is stop_include:
            break
        if key in inc.data:
            val = inc.data[key]
    return val


def variant_keys():
    """Every key of the Kotlin VariantKeys sets (the keys `extend_default_config_length` touches)."""
    with open(VARIANT_KEYS_KT, encoding="utf-8") as f:
        text = "\n".join(line for line in f if not line.lstrip().startswith("//"))
    return set(re.findall(r'"([a-z0-9_]+)"', text))


def check(tree, defaults, override_keys):
    errors = []
    vkeys = variant_keys() - set(override_keys)
    included = {inc.index: inc for r in tree.records for inc in r.includes}
    for inc in included.values():
        if inc.instantiable:
            errors.append("F4: %s %s/%s is included but instantiable (Orca skips it); Flattener would apply it" % (inc.kind, inc.vendor, inc.name))
        if inc.parent is not None or inc.includes:
            errors.append("F4: included preset %s %s/%s has a parent / includes (Orca applies its resolved diff; Flattener only its own keys)"
                          % (inc.kind, inc.vendor, inc.name))
    for r in tree.records:
        if r.kind == "model":
            continue
        kd = defaults.get(r.kind, {})
        for inc in r.includes:
            for k, v in inc.data.items():
                if k in SKIP or k not in kd or not _equals_default(v, kd[k]):
                    continue
                prior = _set_before(r, k, inc)
                if prior is not None and _norm(prior) != _norm(v):
                    errors.append("F4: include %s of %s/%s sets %s to the kind default, Orca would not let it override %r"
                                  % (inc.name, r.vendor, r.name, k, prior))
        for k, v in r.data.items():
            if k not in vkeys or not isinstance(v, list):
                continue
            if all(x == "nil" for x in v):  # an empty array is deserialized as "" (one 0 / empty), not nil, for numeric vectors
                prior = _set_before(r, k)
                if prior is not None and not (isinstance(prior, list) and all(x == "nil" for x in prior)):
                    errors.append("F5: %s %s/%s has an all-nil %s but an ancestor sets %r (Orca refills from the parent, Flattener from the default)"
                                  % (r.kind, r.vendor, r.name, k, prior))
    return errors
