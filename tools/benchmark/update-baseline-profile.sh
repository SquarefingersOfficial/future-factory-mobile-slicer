#!/usr/bin/env bash
# Regenerates the Android baseline profile and copies it to composeApp/src/androidMain/baseline-prof.txt.
# Runs BaselineProfileGenerator on the Gradle managed emulator `pixel6Api34` (benchmark/build.gradle.kts): Gradle downloads the system
# image on first use (~1 GB, ~/.android) and boots the emulator headless, so no device or emulator needs to be open. Used by the CI job
# generate_baseline_profile (MRs, beta and release tags) and locally.
#   tools/benchmark/update-baseline-profile.sh
set -euo pipefail
cd "$(dirname "$0")/../.."
device=pixel6Api34
./gradlew ":benchmark:${device}BenchmarkAndroidTest" --no-daemon \
  -Pandroid.testoptions.manageddevices.emulator.gpu=swiftshader_indirect \
  -Pandroid.testInstrumentationRunnerArguments.class=de.crysxd.pocketknife.benchmark.BaselineProfileGenerator \
  -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.enabledRules=BaselineProfile
profile=$(find benchmark/build/outputs/managed_device_android_test_additional_output -name 'BaselineProfileGenerator_generate-*prof.txt' \
  ! -name '*-20*' | sort | tail -1)
[ -n "$profile" ] || { echo "no generated profile under benchmark/build/outputs" >&2; exit 1; }
# The journey must have reached the editor and its sheets; a profile of the projects list alone means the journey broke.
for class in feature/editor/EditorViewModel feature/printers/PrintersViewModel feature/filaments/FilamentsViewModel; do
  grep -q "de/crysxd/pocketknife/$class" "$profile" || { echo "profile misses $class: the journey did not reach it" >&2; exit 1; }
done
cp "$profile" composeApp/src/androidMain/baseline-prof.txt
echo "baseline profile: $(wc -l < composeApp/src/androidMain/baseline-prof.txt | tr -d ' ') rules -> composeApp/src/androidMain/baseline-prof.txt"
