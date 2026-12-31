#!/usr/bin/env python3
"""Store release notes from a release tag message.

The annotated tag message of a release tag `x.y.z` has one section per platform, a header line alone on its line:

    Android:
    - Faster slicing
    iOS:
    - Faster slicing

Prints the lines of the requested section (blank lines dropped). Fails when the section is missing or too long
for the store (Play: 500 characters, App Store "What's New": 4000).

Usage: tools/release-notes.py android|ios <tag message file>
"""
import re
import sys

LIMITS = {"android": 500, "ios": 4000}
HEADERS = {"android": "android:", "ios": "ios:"}
SECTION = re.compile(r"^[A-Za-z ]+:$")


def section(text: str, platform: str) -> str:
    inside = False
    lines = []
    for line in text.splitlines():
        stripped = line.strip()
        if SECTION.match(stripped):
            inside = stripped.lower() == HEADERS[platform]
            continue
        if inside and stripped:
            lines.append(line.rstrip())
    return "\n".join(lines)


def main() -> int:
    if len(sys.argv) != 3 or sys.argv[1] not in LIMITS:
        print(__doc__, file=sys.stderr)
        return 2
    platform, path = sys.argv[1], sys.argv[2]
    with open(path, encoding="utf-8") as f:
        notes = section(f.read(), platform)
    if not notes:
        print(f"No '{'iOS' if platform == 'ios' else 'Android'}:' section in the tag message; the store needs release notes", file=sys.stderr)
        return 1
    if len(notes) > LIMITS[platform]:
        print(f"{platform} release notes have {len(notes)} characters, the store allows {LIMITS[platform]}", file=sys.stderr)
        return 1
    print(notes)
    return 0


if __name__ == "__main__":
    sys.exit(main())
