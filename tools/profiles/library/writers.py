"""Deterministic output. Formatting: compact JSON; top-level keys and top-level list items on their own lines."""
import hashlib
import json
import os


def dumps(obj):
    return json.dumps(obj, separators=(",", ":"), ensure_ascii=False)


def write_pretty(path, obj):
    """One line per top-level key; list values of dicts get one line per element (readable `git diff`)."""
    lines = ["{"]
    keys = list(obj)
    for i, k in enumerate(keys):
        v = obj[k]
        comma = "," if i < len(keys) - 1 else ""
        if isinstance(v, list) and v and isinstance(v[0], dict):
            lines.append(dumps(k) + ":[")
            for j, e in enumerate(v):
                lines.append(dumps(e) + ("," if j < len(v) - 1 else ""))
            lines.append("]" + comma)
        else:
            lines.append(dumps(k) + ":" + dumps(v) + comma)
    lines.append("}")
    _write(path, ("\n".join(lines) + "\n").encode("utf-8"))


def _write(path, data):
    with open(path, "wb") as f:
        f.write(data)


def write_pack(path, tree, stripped):
    """Writes pack.jsonl, returns (offsets, lengths) per record index. Offsets are from the bytes written."""
    offsets, lengths = [], []
    pos = 0
    with open(path, "wb") as f:
        for r in tree.records:
            line = dumps(stripped[r.index]).encode("utf-8") + b"\n"
            offsets.append(pos)
            lengths.append(len(line) - 1)  # without the newline
            f.write(line)
            pos += len(line)
    return offsets, lengths


def sha256_file(path):
    with open(path, "rb") as f:
        return hashlib.sha256(f.read()).hexdigest()


def list_files(d):
    return sorted(f for f in os.listdir(d) if os.path.isfile(os.path.join(d, f)))
