import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.licensee)
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.sentryAndroid)
}

// App version: versions.plist (shared with iOS, tools/version.sh). Read here directly, no CI step needed.
fun versionsPlist(key: String): String {
    val text = rootProject.file("versions.plist").readText()
    return Regex("<key>$key</key>\\s*<string>([^<]+)</string>").find(text)?.groupValues?.get(1)
        ?: error("versions.plist has no $key")
}

// Compose UI lives in commonMain so it can run on iOS later (Android = Compose, iOS = SwiftUI for now).
// Only the Android target is built today.
kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.shared)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.material3)
        }
        androidMain.dependencies {
            implementation(libs.androidx.profileinstaller)
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.lifecycle.viewmodel)
            implementation(libs.androidx.core)
            // Crash reporting: sentry-android incl. the NDK integration (SIGSEGV in libpocketknife). MIT, no Play Services.
            implementation(libs.sentry.android)
            // Store review prompt (store-review spec AC9): Play In-App Review. Proprietary, approved exception (root build.gradle.kts).
            implementation(libs.play.review)
        }
    }
}

// Shared state classes live in another module, so Compose would treat them as unstable and recompose every row per
// keystroke. The config marks them stable (they are immutable data classes) so equal rows are skipped.
// Reports: ./gradlew :composeApp:assembleRelease -PcomposeReports (output in composeApp/build/compose-reports).
composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
    if (providers.gradleProperty("composeReports").isPresent) {
        reportsDestination = layout.buildDirectory.dir("compose-reports")
        metricsDestination = layout.buildDirectory.dir("compose-reports")
    }
}

android {
    namespace = "de.crysxd.pocketknife"
    compileSdk = 36

    defaultConfig {
        applicationId = "de.crysxd.pocketknife"
        minSdk = 29
        targetSdk = 36
        versionCode = versionsPlist("VersionCode").toInt()
        versionName = versionsPlist("VersionName")
        // The engine is arm64 only; keeps the Sentry NDK libraries of other ABIs out of the APK as well.
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    // three.js plate canvas (web/, `npm run build` → web/dist/web) → assets/web
    sourceSets["main"].assets.srcDirs(rootProject.file("web/dist"))
    // profile library (tools/profiles/library): dist/library → assets/library, uncompressed for offset reads
    sourceSets["main"].assets.srcDirs(rootProject.file("tools/profiles/dist"))
    // Handy models (tools/models): dist/models → assets/models
    sourceSets["main"].assets.srcDirs(rootProject.file("tools/models/dist"))
    androidResources {
        noCompress += listOf("jsonl", "json")
        ignoreAssetsPatterns += "!library-report.txt" // dist/ also holds the diff report; it does not ship
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Release signing comes ONLY from the environment (CI writes the keystore from KEY_FILE_B64; never from files in the repo).
    // Without them an assembleRelease is unsigned; `-PpkLocalRelease` (below) signs with the debug key for local checks.
    val releaseKeystore = rootProject.file(System.getenv("KEY_FILE") ?: "key.keystore")
    val hasReleaseSigning = releaseKeystore.exists() && System.getenv("KEY_STORE_PASSWORD") != null &&
        System.getenv("RELEASE_KEY_ALIAS") != null && System.getenv("RELEASE_KEY_PASSWORD") != null
    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("KEY_STORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("release") {
            // R8: shrink, optimize and obfuscate (smaller and faster app). Rules in proguard-rules.pro; the mapping is
            // build/outputs/mapping/release/mapping.txt (needed to read crash stack traces).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Crash reporting (Sentry) exists only in release builds; debug and benchmark builds never send.
            resValue("bool", "pk_crash_reporting", "true")
            // Local verification of a release build: `./gradlew :composeApp:assembleRelease -PpkLocalRelease` signs with the debug keystore and keeps
            // the debug entry (`pk_crash` / `pk_debug` intent extras, crash test triggers). Never set for a build that ships.
            if (providers.gradleProperty("pkLocalRelease").isPresent) {
                signingConfig = signingConfigs.getByName("debug")
                resValue("bool", "pk_debug_entry", "true")
            } else {
                resValue("bool", "pk_debug_entry", "false")
                if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
            }
        }
        getByName("debug") {
            resValue("bool", "pk_debug_entry", "true")
            resValue("bool", "pk_crash_reporting", "false")
        }
        // Non-debuggable, debug signed, with the debug entry (`pk_debug` intent extra): target of the :benchmark module
        // (macrobenchmarks + baseline profile generator). R8 shrinks but keeps the names (proguard-benchmark.pro) so the generated
        // profile names the source classes. Build: ./gradlew :composeApp:installBenchmark
        create("benchmark") {
            initWith(getByName("release"))
            isDebuggable = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro", "proguard-benchmark.pro")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            resValue("bool", "pk_debug_entry", "true")
            resValue("bool", "pk_crash_reporting", "false")
        }
    }
}

// R8 mapping -> Sentry, so Kotlin frames of release crashes are readable. The plugin writes a mapping UUID into each release build
// (assets/sentry-debug-meta.properties, sent with crash reports to match the mapping) and uploads mapping.txt when a token is set
// (CI: SENTRY_AUTH_TOKEN + SENTRY_ORG). Everything else it can do stays off: no SDK auto-install, no bytecode instrumentation, no
// dependency report or source context in the app, no build telemetry. Engine symbols: tools/crash/upload-symbols.sh.
sentry {
    org.set(providers.environmentVariable("SENTRY_ORG"))
    projectName.set("pocketknife-android")
    authToken.set(providers.environmentVariable("SENTRY_AUTH_TOKEN"))
    ignoredBuildTypes.set(setOf("debug", "benchmark"))
    includeProguardMapping.set(true)
    autoUploadProguardMapping.set(providers.environmentVariable("SENTRY_AUTH_TOKEN").map { it.isNotBlank() }.orElse(false))
    uploadNativeSymbols.set(false)
    includeNativeSources.set(false)
    includeSourceContext.set(false)
    includeDependenciesReport.set(false)
    telemetry.set(false)
    autoInstallation { enabled.set(false) }
    tracingInstrumentation { enabled.set(false) }
}
