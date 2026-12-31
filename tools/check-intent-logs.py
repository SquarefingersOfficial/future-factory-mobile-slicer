#!/usr/bin/env python3
"""Logging rule check: every public `fun on[A-Z]...` intent in shared/ commonMain
must log through Napier in its body, or be listed in ALLOWED with a reason. Run: python3 tools/check-intent-logs.py
Exit code 1 lists the intents that log nothing. Interface / abstract declarations (no body) are skipped."""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent / "shared/src/commonMain/kotlin"

SCROLL = "high-frequency (scroll / visibility report): logging each call would flood the log"
TYPING = "per keystroke / per drag step: the commit or end-of-gesture intent logs"
DELEGATE = "delegates to the overload / intent that logs"

# "File.kt#onName" -> reason
ALLOWED = {
    "SettingsEditor.kt#onTextChanged": TYPING,
    "SettingsEditor.kt#onPickerQueryChanged": TYPING,
    "SettingsEditor.kt#onSearchQueryChanged": TYPING,
    "SettingsEditor.kt#onGcodeChanged": TYPING,
    "SettingsEditor.kt#onAreaCellChanged": TYPING,
    "SettingsEditor.kt#onGroupInView": SCROLL,
    "SettingsEditor.kt#onScrolled": SCROLL,
    "SettingsEditor.kt#onDebugScrollRequested": "debug automation only",
    "SettingsEditor.kt#onDebugScrollFinished": "debug automation only",
    "SettingsEditor.kt#onLayoutChanged": "layout (wide / narrow) report from the UI, not a user action",
    "PrintsViewModel.kt#onRowsInView": SCROLL,
    "PrintsViewModel.kt#onAddScrolled": SCROLL,
    "PrintsViewModel.kt#onSearchChanged": TYPING,
    "FilamentsViewModel.kt#onRowsInView": SCROLL,
    "FilamentsViewModel.kt#onAddScrolled": SCROLL,
    "FilamentsViewModel.kt#onSearchChanged": TYPING,
    "FilamentsViewModel.kt#onSheetSearchChanged": TYPING,
    "PrintersViewModel.kt#onRowsInView": SCROLL,
    "PrintersViewModel.kt#onAddScrolled": SCROLL,
    "PrintersViewModel.kt#onSearchChanged": TYPING,
    "ProjectsViewModel.kt#onSearchChanged": TYPING,
    "ProjectsViewModel.kt#onRenameTextChanged": TYPING,
    "EditorViewModel.kt#onRenameTextChanged": TYPING,
    "EditorViewModel.kt#onFieldTextChanged": TYPING,
    "EditorViewModel.kt#onPositionTyped": TYPING,
    "EditorViewModel.kt#onAngleTyped": TYPING,
    "EditorViewModel.kt#onScaleTyped": TYPING,
    "EditorViewModel.kt#onSizeTyped": TYPING,
    "EditorViewModel.kt#onObjectDragged": TYPING,
    "SidebarResizeViewModel.kt#onDragged": TYPING,
    "EditorViewModel.kt#onArrangeSheetCoverage": SCROLL,
    "EditorViewModel.kt#onLayerChanged": "slider drag, per step",
    "EditorViewModel.kt#onMoveChanged": "slider drag, per step",
    "EditorViewModel.kt#onLayerStepped": "stepper taps in the preview, per step",
    "EditorViewModel.kt#onMoveStepped": "stepper taps in the preview, per step",
    "EditorViewModel.kt#onPaintStrokeStep": "per brush step (up to 60 a second): onPaintStrokeEnd logs the stroke with its timing",
    "EditorViewModel.kt#onPaintApplied": "per engine render the canvas confirms (every brush step)",
    "EditorViewModel.kt#onCanvasEvent": "dispatcher: each event it routes logs where it matters (tap intents, loaded, error)",
    "EditorViewModel.kt#onFilePicked": DELEGATE,
    "ProjectsViewModel.kt#onFilePicked": DELEGATE,
    "ProfileImportViewModel.kt#onFilePicked": DELEGATE,
    "IncomingContentRouter.kt#onLinkOpened": "logs through its branches (returns Boolean)",
}

DECL = re.compile(r"^(\s*)((?:public |override |internal )*)fun (on[A-Z]\w*)\(")


def body_of(lines, start):
    """Text of the function starting at `start` (declaration line) up to its end, or None without a body."""
    text = "\n".join(lines[start:start + 400])
    depth = 0
    seen_paren = False
    i = 0
    # skip the parameter list
    while i < len(text):
        c = text[i]
        if c == "(":
            depth += 1
            seen_paren = True
        elif c == ")":
            depth -= 1
            if seen_paren and depth == 0:
                i += 1
                break
        i += 1
    rest = text[i:]
    head = rest.split("\n", 1)[0].strip()
    if head.startswith("{") or head.startswith(": Unit {") or re.match(r"^:\s*\w+\s*\{", head):
        d = 0
        for j, c in enumerate(rest):
            if c == "{":
                d += 1
            elif c == "}":
                d -= 1
                if d == 0:
                    return rest[: j + 1]
        return rest
    if head.startswith("=") or re.match(r"^:\s*[\w<>?]+\s*=", head):
        return rest.split("\n\n", 1)[0]
    return None  # abstract / interface


def main():
    missing = []
    checked = 0
    stale = set(ALLOWED)
    for path in sorted(ROOT.rglob("*.kt")):
        if "/core/logging/" in str(path):
            continue
        lines = path.read_text().split("\n")
        for n, line in enumerate(lines):
            m = DECL.match(line)
            if not m or "private " in m.group(2):
                continue
            name = m.group(3)
            body = body_of(lines, n)
            if body is None:
                continue
            checked += 1
            key = f"{path.name}#{name}"
            if key in ALLOWED:
                stale.discard(key)
                continue
            if "Napier." not in body:
                missing.append(f"{path.relative_to(ROOT.parent.parent.parent)}:{n + 1} {name}")
    print(f"checked {checked} intents, {len(ALLOWED)} allow-listed")
    if stale:
        print("allow-list entries that match no intent (remove them):", ", ".join(sorted(stale)))
    if missing:
        print("intents without a Napier call:")
        for item in missing:
            print("  " + item)
    return 1 if (missing or stale) else 0


if __name__ == "__main__":
    sys.exit(main())
