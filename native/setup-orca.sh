#!/usr/bin/env bash
# From-scratch engine setup: clone the pinned OrcaSlicer tag into native/OrcaSlicer, apply orca-mobile.patch and build
# the native deps per target into native/OrcaSlicer/deps/dest-<target>/usr/local. After this, ./build.sh builds the engine.
# Everything lands in gitignored folders inside native/.
#   ./setup-orca.sh clone                    # clone + patch (no-op if native/OrcaSlicer exists)
#   ./setup-orca.sh deps <android|ios|ios-sim>
#   ./setup-orca.sh all                      # clone + deps for all three targets
# Env: KEEP_DEPS_BUILD=1 keeps deps/build-<target> (several GB each; only needed to rebuild a single dep).
set -euo pipefail
ORCA_TAG=v2.5.5   # pinned Orca tag; bump together with the profile library

HERE="$(cd "$(dirname "$0")" && pwd)"
ORCA="$HERE/OrcaSlicer"
JOBS="${JOBS:-$(sysctl -n hw.ncpu)}"
# Deps the mobile libslic3r build needs. EXPAT: Orca >= 2.5.2 builds it as a dep on Apple
# and when no system expat >= 2.10 is found (always the case for the NDK).
DEPS=(dep_Eigen dep_Cereal dep_PNG dep_JPEG dep_EXPAT dep_libnoise dep_Qhull dep_Draco dep_TBB dep_Boost dep_NLopt
      dep_GMP dep_MPFR dep_CGAL dep_OpenSSL dep_OpenCV dep_Assimp dep_OCCT dep_OpenVDB)

clone() {
  if [ -e "$ORCA" ]; then
    echo "native/OrcaSlicer exists ($(git -C "$ORCA" describe --tags 2>/dev/null || echo '?')), not cloning"
    return
  fi
  git clone --depth 1 --branch "$ORCA_TAG" https://github.com/OrcaSlicer/OrcaSlicer.git "$ORCA"
  git -C "$ORCA" apply "$HERE/orca-mobile.patch"
}

deps() { # target
  local t=$1 tc
  case "$t" in
    android) tc=android-arm64.cmake ;;
    ios) tc=ios-arm64.cmake ;;
    ios-sim) tc=ios-sim-arm64.cmake ;;
    *) echo "unknown target $t" >&2; exit 2 ;;
  esac
  # Resolve symlinks: the deps bake absolute paths into their installed config files, and a worktree path would go stale.
  local orca; orca="$(cd -P "$ORCA" && pwd)"
  local build="$orca/deps/build-$t" dest="$orca/deps/dest-$t"
  # MPFR's configure needs makeinfo from brew texinfo.
  export PATH="/opt/homebrew/opt/texinfo/bin:/opt/homebrew/bin:$PATH"
  if [ "$t" = android ]; then
    # Autotools deps (GMP, MPFR) look for aarch64-linux-android-ar etc. and else take the host tools. Xcode 27's /usr/bin/ar
    # silently writes an EMPTY archive from ELF objects (libgmp.a of 96 bytes -> MPFR: "libgmp not found"), so put the
    # NDK's llvm tools on PATH under the host-prefixed names.
    local ndk="${ANDROID_NDK_HOME:-$HOME/Library/Android/sdk/ndk/android-ndk-r27c}" shims="$build/ndk-shims" tool
    mkdir -p "$shims"
    for tool in ar ranlib nm strip objdump; do
      ln -sfn "$(ls -d "$ndk"/toolchains/llvm/prebuilt/*/bin/llvm-$tool)" "$shims/aarch64-linux-android-$tool"
    done
    export PATH="$shims:$PATH"
  fi
  cmake -S "$orca/deps" -B "$build" -G Ninja -DCMAKE_BUILD_TYPE=Release -DSLIC3R_CAD=OFF \
    -DCMAKE_TOOLCHAIN_FILE="$HERE/toolchains/$tc" -DDESTDIR="$dest"
  ninja -C "$build" -j"$JOBS" "${DEPS[@]}"
  local prefix="$dest/usr/local"
  # libslic3r looks for OpenCASCADE, OCCT installs lib/cmake/occt.
  ln -sfn occt "$prefix/lib/cmake/OpenCASCADE"
  if [ "$t" != android ]; then
    # OCCT's exported targets name AppKit, which does not exist on iOS.
    sed -i '' 's#/System/Library/Frameworks/AppKit.framework#-framework UIKit#g' \
      "$prefix/lib/cmake/occt/OpenCASCADEVisualizationTargets.cmake"
  fi
  [ "${KEEP_DEPS_BUILD:-0}" = 1 ] || rm -rf "$build"
}

case "${1:-all}" in
  clone) clone ;;
  deps) deps "${2:?target: android | ios | ios-sim}" ;;
  all) clone; deps android; deps ios; deps ios-sim ;;
  *) echo "usage: $0 [clone | deps <android|ios|ios-sim> | all]" >&2; exit 2 ;;
esac
