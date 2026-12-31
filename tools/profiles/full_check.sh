#!/bin/bash
# Full-library flattening check against Orca.
# build pk_dump_presets -> dump every instantiable preset of every vendor with Orca's own PresetBundle (iOS simulator host process)
# -> flatten them all with the Kotlin Library and compare (Gradle test FullLibraryOrcaCheck) -> print the summary.
# Writes tools/profiles/dist/orca-full-check.txt (committed). Exit code != 0 on an unexplained difference, a stale
# tools/profiles/library/orca_known_diffs.json entry, or a preset missing on either side.
# Needs: iOS simulator + the Orca build, about 1 minute. Dump goes to $PK_ORCA_FULL_DIR (default $TMPDIR/pk-orca-full), never into the repo.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
[ -n "${DEVELOPER_DIR:-}" ] || source "$ROOT/tools/xcode_env.sh"   # from repo-root xcode_version
export DEVELOPER_DIR
export PATH="/opt/homebrew/bin:$PATH"
SIM="${PK_SIM:-7F05E8BE-0791-4B0B-9D92-FB1D0B389F90}"
OUT="${PK_ORCA_FULL_DIR:-${TMPDIR:-/tmp}/pk-orca-full}"
OUT="${OUT%/}"
PROFILES="$(cd "$ROOT/native/OrcaSlicer/resources/profiles" && pwd -P)"

echo "== build pk_dump_presets"
ninja -C "$ROOT/native/build/ios-sim" pk_dump_presets 2>&1 | grep -v "ld: warning" | tail -3

echo "== dump Orca presets to $OUT"
xcrun simctl bootstatus "$SIM" -b >/dev/null 2>&1 || xcrun simctl boot "$SIM" >/dev/null 2>&1 || true
rm -rf "$OUT" && mkdir -p "$OUT"
xcrun simctl spawn "$SIM" "$ROOT/native/build/ios-sim/mobile_extra/pk_dump_presets.app/pk_dump_presets" --all "$PROFILES" "$OUT" | tail -1
if [ -s "$OUT/_failures.txt" ]; then echo "Orca load failures per vendor:"; cat "$OUT/_failures.txt"; fi

echo "== flatten + compare (Gradle)"
status=0
(cd "$ROOT" && PK_ORCA_FULL_DIR="$OUT" ./gradlew :shared:testDebugUnitTest --tests '*FullLibraryOrcaCheck*' -q) || status=$?

echo "== summary (tools/profiles/dist/orca-full-check.txt)"
head -n 40 "$ROOT/tools/profiles/dist/orca-full-check.txt"
if [ "$status" -ne 0 ]; then echo "FULL CHECK FAILED (unexplained differences, stale known diffs, or missing presets); see the report above"; fi
exit "$status"
