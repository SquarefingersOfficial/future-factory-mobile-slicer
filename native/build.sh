#!/usr/bin/env bash
# Builds libpocketknife for Android (arm64 .so) and iOS (device + simulator XCFramework)
# and copies results into ../libs. Needs native/OrcaSlicer with deps in OrcaSlicer/deps/dest-{android,ios,ios-sim}:
# ./setup-orca.sh creates them from scratch. OrcaSlicer/ and build/ may be symlinks (worktrees share
# the main checkout's copies; resolved below so existing CMake build trees keep matching their cached source/binary dirs).
#   ./build.sh [android|ios|ios-sim|xcframework|all]
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
if [ ! -d "$HERE/OrcaSlicer/deps" ]; then
  echo "native/OrcaSlicer missing: run native/setup-orca.sh first (or symlink the main checkout's native/OrcaSlicer)" >&2; exit 1
fi
ORCA="$(cd -P "$HERE/OrcaSlicer" && pwd)"
BUILD="$(mkdir -p "$HERE/build" && cd -P "$HERE/build" && pwd)"
JOBS="${JOBS:-$(sysctl -n hw.ncpu)}"

common_args=(
  -G Ninja -DCMAKE_BUILD_TYPE=Release
  -DORCA_MOBILE=ON -DSLIC3R_GUI=OFF -DSLIC3R_CAD=OFF -DSLIC3R_STATIC=ON -DSLIC3R_PCH=OFF
  -DBUILD_TESTS=OFF -DSLIC3R_ENC_CHECK=OFF
  -DORCA_MOBILE_EXTRA_DIR="$HERE/pocketknife"
)

build() { # name toolchain deps-dir [extra args...]
  local name=$1 tc=$2 prefix="$ORCA/deps/$3/usr/local"; shift 3
  local dir="$BUILD/$name"
  # Always (re)configure: cheap on an existing tree, picks up ORCA_MOBILE_EXTRA_DIR / source changes.
  cmake -S "$ORCA" -B "$dir" "${common_args[@]}" \
    -DCMAKE_TOOLCHAIN_FILE="$HERE/toolchains/$tc" \
    -DCMAKE_PREFIX_PATH="$prefix" -DCMAKE_FIND_ROOT_PATH="$prefix" "$@" > "$dir.configure.log"
  ninja -C "$dir" -j"$JOBS" pocketknife
}

android() {
  build android android-arm64.cmake dest-android \
    -DOpenCV_DIR="$ORCA/deps/dest-android/usr/local/sdk/native/jni"
  mkdir -p "$ROOT/libs/android/arm64-v8a"
  # The link keeps the symbol table and DWARF (1.1 GB). Copy with the symbol table only (30 MB) -> $BUILD/symbols (outside git;
  # tools/crash/upload-symbols.sh uploads it to Sentry; same build id as the stripped .so shipped in libs/), stripped copy -> libs/.
  local strip; strip="$(ls -d "${ANDROID_NDK_HOME:-$HOME/Library/Android/sdk/ndk/android-ndk-r27c}"/toolchains/llvm/prebuilt/*/bin/llvm-strip)"
  mkdir -p "$BUILD/symbols/android"
  "$strip" --strip-debug -o "$BUILD/symbols/android/libpocketknife.so" "$BUILD/android/mobile_extra/libpocketknife.so"
  "$strip" -o "$ROOT/libs/android/arm64-v8a/libpocketknife.so" "$BUILD/android/mobile_extra/libpocketknife.so"
}

# iOS: keep the unstripped binary (same LC_UUID as the stripped one) in $BUILD/symbols before `strip -x`, for Sentry.
strip_ios() { # name
  local bin="$BUILD/$1/mobile_extra/PocketKnife.framework/PocketKnife" kept="$BUILD/symbols/$1/PocketKnife"
  mkdir -p "$BUILD/symbols/$1"
  # A re-run without a relink finds the already stripped binary (same UUID as the kept copy): keep the copy.
  if [ "$(dwarfdump --uuid "$bin" 2>/dev/null)" != "$(dwarfdump --uuid "$kept" 2>/dev/null)" ]; then cp "$bin" "$kept"; fi
  strip -x "$bin"
}
ios()     { build ios ios-arm64.cmake dest-ios; strip_ios ios; }
ios_sim() { build ios-sim ios-sim-arm64.cmake dest-ios-sim; strip_ios ios-sim; }

xcframework() {
  rm -rf "$ROOT/libs/ios/PocketKnife.xcframework"
  mkdir -p "$ROOT/libs/ios"
  xcodebuild -create-xcframework \
    -framework "$BUILD/ios/mobile_extra/PocketKnife.framework" \
    -framework "$BUILD/ios-sim/mobile_extra/PocketKnife.framework" \
    -output "$ROOT/libs/ios/PocketKnife.xcframework"
  # App Store upload rejects an embedded framework without MinimumOSVersion (ITMS 90360 / 90530 / 90208); CMake's default
  # framework Info.plist has none. Take it from the binary's LC_BUILD_VERSION so the two always agree.
  local fw minos
  for fw in "$ROOT"/libs/ios/PocketKnife.xcframework/*/PocketKnife.framework; do
    minos="$(xcrun vtool -show-build "$fw/PocketKnife" | awk '/minos/ {print $2; exit}')"
    plutil -replace MinimumOSVersion -string "$minos" "$fw/Info.plist"
  done
}

case "${1:-all}" in
  android) android ;;
  ios) ios ;;
  ios-sim) ios_sim ;;
  xcframework) xcframework ;;
  all) android; ios; ios_sim; xcframework ;;
esac
