#!/usr/bin/env bash
# Uploads debug symbols to Sentry so crash reports of release builds are symbolicated. CI calls this script from the build jobs.
# Org and auth token come ONLY from the environment (SENTRY_ORG, SENTRY_AUTH_TOKEN):
#   SENTRY_ORG=... SENTRY_AUTH_TOKEN=... tools/crash/upload-symbols.sh android
#   SENTRY_AUTH_TOKEN=... tools/crash/upload-symbols.sh ios [extra dSYM / Mach-O paths ...]
#   SENTRY_AUTH_TOKEN=... tools/crash/upload-symbols.sh check          # token + org reachable, nothing uploaded
# What goes up:
#   android  native/build/symbols/android/libpocketknife.so (engine; symbol table only: the full DWARF copy is 1.1 GB)
#            -> project pocketknife-android. The R8 mapping (Kotlin frames) is not uploaded here: the Sentry Gradle plugin
#            (composeApp/build.gradle.kts) links it to each release build and uploads it during the Gradle build when SENTRY_AUTH_TOKEN is set.
#   ios      dSYMs found below the iOS build products (default: iosApp/build/dsyms) plus the unstripped
#            engine binaries native/build/symbols/ios*/PocketKnife -> project pocketknife-ios.
# Idempotent: files Sentry already has are reported as already present.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
# native/build may be a symlink (worktrees can share one build tree) and is missing on CI (set -e would end the script silently here).
if [ -d "$ROOT/native/build" ]; then SYMBOLS="$(cd -P "$ROOT/native/build" && pwd)/symbols"; else SYMBOLS="$ROOT/native/build/symbols"; fi
ORG="${SENTRY_ORG:?set SENTRY_ORG (the Sentry organization slug)}"
URL="${SENTRY_URL:-}" # the org token embeds its region; set SENTRY_URL (e.g. https://de.sentry.io) only to override
: "${SENTRY_AUTH_TOKEN:?set SENTRY_AUTH_TOKEN }"
export SENTRY_AUTH_TOKEN
cli() { if [ -n "$URL" ]; then sentry-cli --url "$URL" "$@"; else sentry-cli "$@"; fi; }

android() {
  local engine="$SYMBOLS/android/libpocketknife.so"
  # CI has no native/build: fall back to the shipped (stripped) engine from git-lfs; same build id, Sentry still gets the unwind tables.
  [ -f "$engine" ] || engine="$ROOT/libs/android/arm64-v8a/libpocketknife.so"
  [ -f "$engine" ] || { echo "no engine binary: run native/build.sh android" >&2; exit 1; }
  cli debug-files upload --org "$ORG" --project pocketknife-android --type elf "$engine"
}

ios() {
  local paths=("$@") f
  [ ${#paths[@]} -gt 0 ] || paths=("$ROOT/iosApp/build/dsyms")
  for f in "$SYMBOLS"/ios*/PocketKnife; do [ -f "$f" ] && paths+=("$f"); done
  # CI: no native/build, use the shipped device engine binary from git-lfs
  [ -d "$SYMBOLS/ios" ] || paths+=("$ROOT/libs/ios/PocketKnife.xcframework/ios-arm64/PocketKnife.framework/PocketKnife")
  cli debug-files upload --org "$ORG" --project pocketknife-ios "${paths[@]}"
}

case "${1:-}" in
  android) android ;;
  ios) shift; ios "$@" ;;
  check) cli info ;;
  *) echo "usage: $0 android | ios [paths...] | check" >&2; exit 2 ;;
esac
