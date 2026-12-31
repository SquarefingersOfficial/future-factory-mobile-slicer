#!/usr/bin/env bash
# versions.plist is the single source of the app version. Android reads it directly (composeApp/build.gradle.kts);
# iOS reads iosApp/Version.xcconfig, generated from it (committed, so `xcodegen generate` needs no setup).
#   tools/version.sh          regenerate iosApp/Version.xcconfig
#   tools/version.sh --check  fail when the xcconfig is out of date (test job)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NAME=$(plutil -extract VersionName raw -o - "$ROOT/versions.plist")
CODE=$(plutil -extract VersionCode raw -o - "$ROOT/versions.plist")
EXPECTED=$(printf 'MARKETING_VERSION = %s\nCURRENT_PROJECT_VERSION = %s\n' "$NAME" "$CODE")
if [ "${1:-}" = "--check" ]; then
  [ "$(cat "$ROOT/iosApp/Version.xcconfig")" = "$EXPECTED" ] || { echo "iosApp/Version.xcconfig is out of date: run tools/version.sh" >&2; exit 1; }
else
  printf '%s\n' "$EXPECTED" > "$ROOT/iosApp/Version.xcconfig"
fi
echo "version $NAME ($CODE)"
