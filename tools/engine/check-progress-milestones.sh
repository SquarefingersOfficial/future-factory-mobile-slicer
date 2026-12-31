#!/usr/bin/env bash
# Compares Orca's progress milestones (set_status percentages in libslic3r) with the list the app's
# SliceProgressEstimator uses to keep the bar moving between steps. Run after every libslic3r update.
# Exit 1 if they differ → update MILESTONES (and the KDoc) in SliceProgressEstimator.kt.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
SRC="$ROOT/native/OrcaSlicer/src/libslic3r"
KT="$ROOT/shared/src/commonMain/kotlin/de/crysxd/pocketknife/feature/editor/SliceProgressEstimator.kt"

orca=$(/usr/bin/grep -h -o -E 'set_status\([0-9]+' "$SRC"/Print.cpp "$SRC"/PrintObject.cpp "$SRC"/PrintObjectSlice.cpp "$SRC"/GCode.cpp \
  | /usr/bin/grep -o -E '[0-9]+$' | sort -n -u | tr '\n' ' ')
app=$(/usr/bin/grep -o -E 'MILESTONES = listOf\([^)]*\)' "$KT" | /usr/bin/grep -o -E '[0-9]+\.0' | sed 's/\.0$//' \
  | /usr/bin/grep -v -x 100 | sort -n -u | tr '\n' ' ')

echo "Orca set_status: $orca"
echo "App milestones:  $app"
if [ "$orca" != "$app" ]; then
  echo "MISMATCH: update MILESTONES in $KT (and check the G-code 'layer N' message in GCode.cpp)" >&2
  exit 1
fi
/usr/bin/grep -q 'Generating G-code: layer %1%' "$SRC/GCode.cpp" || { echo "G-code layer message changed (LAYER regex in SliceProgressEstimator)" >&2; exit 1; }
echo "OK"
