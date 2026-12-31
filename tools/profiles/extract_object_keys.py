#!/usr/bin/env python3
"""Extracts the per-object option keys of Orca (the options of PrintObjectConfig and PrintRegionConfig in libslic3r/PrintConfig.hpp)
into generated/object_keys.json. These are the keys the engine accepts as per-object settings (native/pocketknife `is_per_object_key`).
gen_print_schema.py reads the committed JSON, so the schema build does not need the Orca checkout.

Usage (repo root):  python3 -I tools/profiles/extract_object_keys.py [--check] [path/to/PrintConfig.hpp]
  --check   writes nothing; exits 1 when the committed JSON differs from what the header gives.
Deterministic (keys sorted). Fails when a class block is not found or yields no keys.
"""
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
DST = os.path.join(ROOT, "tools/profiles/generated/object_keys.json")
DEFAULT_HPP = os.path.join(ROOT, "native/OrcaSlicer/src/libslic3r/PrintConfig.hpp")
CLASSES = ("PrintObjectConfig", "PrintRegionConfig")
ELEMENT = re.compile(r"^\s*\(\(\s*[A-Za-z_][\w:]*(?:<[^>]*>)?\s*,\s*(\w+)\s*\)\)")


class ExtractError(Exception):
    pass


def keys_of(text, cls):
    """Option names of `PRINT_CONFIG_CLASS_DEFINE(cls, ...)`: the `((Type, name))` lines until the closing `)` of the macro."""
    start = re.search(r"PRINT_CONFIG_CLASS_DEFINE\(\s*%s\s*," % cls, text)
    if not start:
        raise ExtractError("class %s not found" % cls)
    keys = []
    for line in text[start.end():].splitlines():
        if line.strip() in (")", ");"):
            break
        m = ELEMENT.match(line)
        if m:  # lines that start with // never match
            keys.append(m.group(1))
    if not keys:
        raise ExtractError("class %s has no options" % cls)
    return keys


def extract(text):
    keys = sorted({k for cls in CLASSES for k in keys_of(text, cls)})
    return {"classes": list(CLASSES), "keys": keys}


def dump(data):
    return json.dumps(data, indent=1) + "\n"


def main(argv):
    check = "--check" in argv
    paths = [a for a in argv if not a.startswith("--")]
    hpp = paths[0] if paths else DEFAULT_HPP
    try:
        with open(hpp) as f:
            text = dump(extract(f.read()))
    except (OSError, ExtractError) as e:
        print("extract_object_keys: %s" % e, file=sys.stderr)
        return 1
    if check:
        current = open(DST).read() if os.path.exists(DST) else ""
        if current != text:
            print("extract_object_keys: %s is out of date; run python3 -I tools/profiles/extract_object_keys.py" % os.path.relpath(DST, ROOT), file=sys.stderr)
            return 1
        print("up to date")
        return 0
    with open(DST, "w") as f:
        f.write(text)
    print("wrote %s (%d keys)" % (os.path.relpath(DST, ROOT), len(json.loads(text)["keys"])))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
