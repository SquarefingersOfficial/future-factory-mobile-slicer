"""Compatibility index (AC17): list inversion, condition parser + evaluator, vendor scoping."""
import re

from flatten import Flattener, as_list
from tree import SHARED_VENDOR, BuildError


# ---- condition grammar -------------------------------------------------------------------
#   expr := term ("and" term)*     ("or" does not occur in Orca 2.5.0 conditions, so it is an error: fail closed)
#   term := "printer_notes" ("=~" | "!~") /regex/ | "nozzle_diameter[0]" "==" number
#         | "single_extruder_multi_material" | "!" term | "(" expr ")"
class ConditionError(Exception):
    pass


_TOKEN = re.compile(r"""\s*(?:
    (?P<regex>=~|!~)\s*/(?P<re>(?:[^/\\]|\\.)*)/ |
    (?P<num>-?\d+(?:\.\d+)?) |
    (?P<word>[A-Za-z_][A-Za-z_0-9]*(?:\[0\])?) |
    (?P<op>==|\(|\)|!)
)""", re.X)


def _tokenize(text):
    pos = 0
    out = []
    text = text.rstrip()
    while pos < len(text):
        m = _TOKEN.match(text, pos)
        if not m or m.end() == pos:
            raise ConditionError("cannot tokenize at %r" % text[pos:pos + 20])
        pos = m.end()
        if m.group("regex"):
            out.append(("rx", m.group("regex"), m.group("re")))
        elif m.group("num") is not None:
            out.append(("num", m.group("num")))
        elif m.group("word"):
            out.append(("word", m.group("word")))
        else:
            out.append(("op", m.group("op")))
    return out


def translate_regex(boost_re):
    """Boost Perl syntax to Python re. The tree uses plain constructs only; anything unusual fails."""
    if re.search(r"\(\?|\[\[:|\\[pPzZGKAbBXRhHvVQE]|\\[0-9]", boost_re):
        raise ConditionError("regex construct not supported: %r" % boost_re)
    try:
        return re.compile(boost_re, re.DOTALL)
    except re.error as e:
        raise ConditionError("bad regex %r: %s" % (boost_re, e))


def parse_condition(text):
    """Returns (ast, shapes). ast nodes are tuples. shapes = list of shape names used."""
    tokens = _tokenize(text)
    pos = [0]
    shapes = []

    def peek():
        return tokens[pos[0]] if pos[0] < len(tokens) else None

    def take():
        t = peek()
        pos[0] += 1
        return t

    def expr():
        node = term()
        while peek() == ("word", "and"):
            take()
            shapes.append("and")
            node = ("and", node, term())
        return node

    def term():
        t = take()
        if t is None:
            raise ConditionError("unexpected end")
        if t == ("op", "("):
            node = expr()
            if take() != ("op", ")"):
                raise ConditionError("missing )")
            return node
        if t == ("op", "!"):
            shapes.append("not")
            return ("not", term())
        if t == ("word", "printer_notes"):
            r = take()
            if not r or r[0] != "rx":
                raise ConditionError("printer_notes needs =~ or !~ /regex/")
            shapes.append("printer_notes" + r[1])
            node = ("rx", translate_regex(r[2]))
            return node if r[1] == "=~" else ("not", node)
        if t == ("word", "nozzle_diameter[0]"):
            if take() != ("op", "=="):
                raise ConditionError("nozzle_diameter[0] needs ==")
            n = take()
            if not n or n[0] != "num":
                raise ConditionError("nozzle_diameter[0] == needs a number")
            shapes.append("nozzle_diameter[0]==")
            return ("noz", float(n[1]))
        if t == ("word", "single_extruder_multi_material"):
            shapes.append("single_extruder_multi_material")
            return ("sem",)
        raise ConditionError("unknown term %r" % (t,))

    node = expr()
    if peek() is not None:
        raise ConditionError("trailing tokens %r" % (peek(),))
    return node, shapes


def evaluate(node, ctx):
    op = node[0]
    if op == "and":
        return evaluate(node[1], ctx) and evaluate(node[2], ctx)
    if op == "not":
        return not evaluate(node[1], ctx)
    if op == "rx":  # Orca: boost::regex_match = whole string
        return node[1].fullmatch(ctx["printer_notes"]) is not None
    if op == "noz":
        return ctx["nozzle"] is not None and ctx["nozzle"] == node[1]
    if op == "sem":
        return ctx["sem"]
    raise AssertionError(op)


def variant_context(flat, rec):
    noz = as_list(flat.get(rec, "nozzle_diameter", ""))
    try:
        nozzle = float(noz[0]) if noz else None
    except ValueError:
        nozzle = None
    return {"printer_notes": str(flat.get(rec, "printer_notes", "")), "nozzle": nozzle,
            "sem": str(flat.get(rec, "single_extruder_multi_material", "0")) in ("1", "true")}


# ---- index -----------------------------------------------------------------------------------
def build_compat(tree, defaults, known_issues, stats):
    """Returns (universal, by_variant) with record indices. Fills stats (shape counts, issue hits)."""
    flat = Flattener(defaults)
    variants = [r for r in tree.records if r.kind == "machine" and r.instantiable]
    variant_names = {}
    for r in tree.records:
        if r.kind == "machine":
            variant_names.setdefault(r.name, []).append(r)
    by_vendor = {}
    for v in variants:
        by_vendor.setdefault(v.vendor, []).append(v)
    ctxs = {v.index: variant_context(flat, v) for v in variants}
    allowed_dangling = {(i["kind"], i["vendor"], i["preset"], i["name"]) for i in known_issues.get("dangling_compat_names", [])}
    used_dangling = set()
    cond_cache = {}
    shape_counts = stats.setdefault("shapes", {})
    universal = {"filament": [], "process": []}
    by_variant = {v.index: {"filament": [], "process": []} for v in variants}
    stats["compatible_prints"] = 0
    cond_presets = 0

    for p in tree.records:  # dangling names are checked on every preset (abstract ones too), own keys only
        if p.kind in ("filament", "process"):
            for name in as_list(p.data.get("compatible_printers", [])):
                if name != "" and name not in variant_names:
                    key = (p.kind, p.vendor, p.name, name)
                    if key in allowed_dangling:
                        used_dangling.add(key)
                    else:
                        tree.errors.append("%s %s/%s: compatible_printers names no known variant: %r" % (p.kind, p.vendor, p.name, name))

    for p in tree.records:
        if p.kind not in ("filament", "process") or not p.instantiable:
            continue
        if flat.get(p, "compatible_prints", []) not in ([], "") or flat.get(p, "compatible_prints_condition", "") != "":
            stats["compatible_prints"] += 1
        lst = [n for n in as_list(flat.get(p, "compatible_printers", [])) if n != ""]
        cond = str(flat.get(p, "compatible_printers_condition", "")).strip()
        out = by_variant
        kind = p.kind
        scope = [p.vendor] if p.vendor == SHARED_VENDOR else [p.vendor, SHARED_VENDOR]
        if lst:
            for name in lst:
                targets = variant_names.get(name)
                if not targets:
                    continue
                for t in targets:
                    if t.instantiable and (t.vendor == p.vendor or p.vendor == SHARED_VENDOR):
                        out[t.index][kind].append(p.index)
        elif cond:
            cond_presets += 1
            if cond not in cond_cache:
                try:
                    cond_cache[cond] = parse_condition(cond)
                except ConditionError as e:
                    tree.errors.append("%s %s/%s: unsupported compatible_printers_condition %r: %s" % (p.kind, p.vendor, p.name, cond, e))
                    cond_cache[cond] = None
                    continue
                for s in set(cond_cache[cond][1]):
                    shape_counts[s] = shape_counts.get(s, 0)
            if cond_cache[cond] is None:
                continue
            for s in set(cond_cache[cond][1]):
                shape_counts[s] = shape_counts.get(s, 0) + 1
            ast = cond_cache[cond][0]
            candidates = variants if p.vendor == SHARED_VENDOR else by_vendor.get(p.vendor, [])
            for v in candidates:
                if evaluate(ast, ctxs[v.index]):
                    out[v.index][kind].append(p.index)
        else:
            if p.vendor == SHARED_VENDOR:
                universal[kind].append(p.index)
            else:
                for v in by_vendor.get(p.vendor, []):
                    out[v.index][kind].append(p.index)
    stats["condition_presets"] = cond_presets
    stats["dangling_skipped"] = sorted(used_dangling)
    unused = allowed_dangling - used_dangling
    for u in sorted(unused):
        tree.errors.append("known_issues.json lists a dangling name that no longer occurs (remove it): %r" % (u,))
    for d in (universal, *by_variant.values()):
        for k in d:
            d[k] = sorted(set(d[k]))
    return universal, by_variant
