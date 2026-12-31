# Benchmark build type only: R8 shrinks, but neither optimizes nor obfuscates, so the baseline profile generated from this build names
# the real (source) classes and methods; the release build maps those through its own R8 run. Timings of this build are a little
# slower than release; benchmarks compare compilation modes of the same build, so that is fine.
-dontobfuscate
-dontoptimize
