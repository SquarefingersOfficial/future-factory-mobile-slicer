"""Walk Orca's resources/profiles like Orca does (vendor files' *_list), build records, resolve inherits / include."""
import json
import os

import legacy

KINDS = ["model", "machine", "filament", "process"]
LISTS = [("machine_model_list", "model"), ("machine_list", "machine"), ("filament_list", "filament"),
         ("process_list", "process")]
SHARED_VENDOR = "OrcaFilamentLibrary"
# Keys that are not options but must stay in the pack.
BOOKKEEPING = {"type", "name", "from", "setting_id", "instantiation", "filament_id", "renamed_from", "description",
               "include", "inherits"}


class BuildError(Exception):
    pass


class Record:
    __slots__ = ("kind", "vendor", "name", "path", "data", "index", "parent", "includes", "bom")

    def __init__(self, kind, vendor, name, path, data, bom):
        self.kind = kind
        self.vendor = vendor
        self.name = name
        self.path = path
        self.data = data
        self.bom = bom
        self.index = -1
        self.parent = None
        self.includes = []

    @property
    def key(self):
        return (self.kind, self.vendor, self.name)

    @property
    def instantiable(self):
        # Orca: only an explicit "false" hides a preset.
        return str(self.data.get("instantiation", "true")).lower() != "false"


class Tree:
    def __init__(self):
        self.vendors = {}  # stem -> display name
        self.records = []
        self.by_key = {}
        self.errors = []
        self.warnings = []
        self.bom_files = []  # relative paths
        self.file_hashes = []  # (relpath, sha256) of every file read

    def find(self, kind, vendor, name):
        """Orca's rule: same vendor first, else OrcaFilamentLibrary."""
        return self.by_key.get((kind, vendor, name)) or self.by_key.get((kind, SHARED_VENDOR, name))


def read_json(path):
    import hashlib
    with open(path, "rb") as f:
        raw = f.read()
    bom = raw.startswith(b"\xef\xbb\xbf")
    text = raw.decode("utf-8-sig")
    return json.loads(text), bom, hashlib.sha256(raw).hexdigest()


def load_tree(root):
    tree = Tree()
    stems = sorted(f[:-5] for f in os.listdir(root) if f.endswith(".json") and os.path.isdir(os.path.join(root, f[:-5])))
    listed = set()
    for stem in stems:
        vfile = os.path.join(root, stem + ".json")
        try:
            vdata, _, h = read_json(vfile)
        except ValueError as e:
            tree.errors.append("cannot parse %s.json: %s" % (stem, e))
            continue
        tree.file_hashes.append((stem + ".json", h))
        tree.vendors[stem] = vdata.get("name", stem)
        for list_key, kind in LISTS:
            entries = vdata.get(list_key, [])
            if not isinstance(entries, list):
                continue
            for entry in entries:
                rel = entry["sub_path"]
                path = os.path.join(root, stem, rel)
                listed.add(os.path.normpath(path))
                if not os.path.isfile(path):
                    tree.errors.append("%s: listed file missing: %s" % (stem, rel))
                    continue
                try:
                    data, bom, h = read_json(path)
                except ValueError as e:
                    tree.errors.append("%s/%s: cannot parse: %s" % (stem, rel, e))
                    continue
                relpath = stem + "/" + rel
                tree.file_hashes.append((relpath, h))
                if bom:
                    tree.bom_files.append(relpath)
                name = entry["name"]
                if data.get("name", name) != name:
                    tree.errors.append("%s: list name %r differs from file name %r" % (relpath, name, data.get("name")))
                    continue
                rec = Record(kind, stem, name, relpath, data, bom)
                if rec.key in tree.by_key:
                    tree.errors.append("duplicate %s preset %r in vendor %s" % (kind, name, stem))
                    continue
                tree.by_key[rec.key] = rec
                tree.records.append(rec)
        # unlisted files
        for sub in ("machine", "filament", "process"):
            d = os.path.join(root, stem, sub)
            if os.path.isdir(d):
                for fn in sorted(os.listdir(d)):
                    p = os.path.normpath(os.path.join(d, fn))
                    if fn.endswith(".json") and p not in listed:
                        tree.warnings.append("unlisted file: %s/%s/%s" % (stem, sub, fn))
    tree.records.sort(key=lambda r: (KINDS.index(r.kind), r.vendor, r.name))
    for i, r in enumerate(tree.records):
        r.index = i
    _resolve(tree)
    return tree


def _resolve(tree):
    for r in tree.records:
        parent = r.data.get("inherits")
        if parent:
            p = tree.find(r.kind, r.vendor, parent)
            if p is None:
                tree.errors.append("%s %s/%s: missing parent %r" % (r.kind, r.vendor, r.name, parent))
            else:
                r.parent = p
        inc = r.data.get("include", [])
        if not isinstance(inc, list):
            tree.errors.append("%s %s/%s: include is not a list" % (r.kind, r.vendor, r.name))
            inc = []
        for name in inc:
            p = tree.find(r.kind, r.vendor, name)
            if p is None:
                tree.errors.append("%s %s/%s: missing include %r" % (r.kind, r.vendor, r.name, name))
            else:
                r.includes.append(p)
    # cycles
    for r in tree.records:
        seen = set()
        cur = r
        while cur is not None:
            if cur.index in seen:
                tree.errors.append("%s %s/%s: inherits cycle" % (r.kind, r.vendor, r.name))
                break
            seen.add(cur.index)
            cur = cur.parent


def strip_unknown(rec, known_keys, counter, renamed, rename_dropped):
    """Return the record's data with Orca's legacy keys renamed (legacy.py) and without keys the pinned engine does not know;
    count stripped keys per key."""
    if rec.kind == "model":
        return rec.data
    out = {}
    for k, v in legacy.apply(rec.data, renamed, rename_dropped).items():
        if k in known_keys or k in BOOKKEEPING:
            out[k] = v
        else:
            counter[k] = counter.get(k, 0) + 1
    return out
