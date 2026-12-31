// Macrobenchmarks and the baseline profile generator for the Android app.
// Runs against composeApp's `benchmark` build type (release + R8, debug signed, pk_debug entry on, not debuggable).
// connected* tasks UNINSTALL the app (all its data) after the run: emulator or spare phone only.
//   Timing:   ./gradlew :benchmark:connectedBenchmarkAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=de.crysxd.pocketknife.benchmark.StartupBenchmark
//   Profile:  tools/benchmark/update-baseline-profile.sh (CI: job generate_baseline_profile). It runs BaselineProfileGenerator on the
//             Gradle managed emulator `pixel6Api34` below (Gradle downloads the image and boots it headless) and copies the result to
//             composeApp/src/androidMain/baseline-prof.txt.
plugins {
    alias(libs.plugins.androidTest)
    alias(libs.plugins.kotlinAndroid)
}

android {
    namespace = "de.crysxd.pocketknife.benchmark"
    compileSdk = 36

    defaultConfig {
        minSdk = 29
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        create("benchmark") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    // Gradle managed emulator for the profile generator. AOSP image (no Play services): rootable and enough for BaselineProfileRule.
    @Suppress("UnstableApiUsage")
    testOptions {
        managedDevices {
            allDevices {
                create<com.android.build.api.dsl.ManagedVirtualDevice>("pixel6Api34") {
                    device = "Pixel 6"
                    apiLevel = 34
                    systemImageSource = "aosp"
                }
            }
        }
    }

    targetProjectPath = ":composeApp"
    @Suppress("UnstableApiUsage")
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

androidComponents {
    beforeVariants { it.enable = it.buildType == "benchmark" }
}

dependencies {
    implementation(libs.androidx.test.junit)
    implementation(libs.androidx.test.uiautomator)
    implementation(libs.androidx.benchmark.macro)
}
