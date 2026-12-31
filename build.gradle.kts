plugins {
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.androidTest) apply false
    alias(libs.plugins.kotlinAndroid) apply false
    alias(libs.plugins.sentryAndroid) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.licensee) apply false
    alias(libs.plugins.kotlinSerialization) apply false
}

// AGPL rule: everything shipped in the app must be AGPLv3-compatible.
// `./gradlew licensee` (also part of `check`) fails on any dependency whose license is not listed here.
// Exceptions need an allowDependency(...) with the reason.
subprojects {
    pluginManager.withPlugin("app.cash.licensee") {
        extensions.configure<app.cash.licensee.LicenseeExtension> {
            listOf(
                "Apache-2.0",
                "MIT",
                "BSD-2-Clause",
                "BSD-3-Clause",
                "ISC",
                "Zlib",
                "BSL-1.0",
                "MPL-2.0",
                "LGPL-2.1-or-later",
                "LGPL-3.0-only",
                "LGPL-3.0-or-later",
                "GPL-3.0-only",
                "GPL-3.0-or-later",
                "AGPL-3.0-only",
                "AGPL-3.0-or-later",
                "CC0-1.0",
                "Unlicense",
            ).forEach(::allow)
            unusedAction(app.cash.licensee.UnusedAction.IGNORE)
            // Play Billing Library and its transitive Google Play services artifacts: proprietary (Android Software Development Kit License),
            // approved exception. Exactly these artifacts at these versions, nothing else.
            // A version bump needs a new look at what the library pulls in.
            val androidSdkLicense = "https://developer.android.com/studio/terms.html"
            listOf(
                "com.android.billingclient:billing:9.1.0",
                "com.google.android.gms:play-services-base:18.5.0",
                "com.google.android.gms:play-services-basement:18.9.0",
                "com.google.android.gms:play-services-location:19.0.0",
                "com.google.android.gms:play-services-places-placereport:17.0.0",
                "com.google.android.gms:play-services-tasks:18.2.0",
            ).forEach { coordinate ->
                val (group, artifact, version) = coordinate.split(':')
                allowDependency(group, artifact, version) { because("Approved exception (Play Billing); license $androidSdkLicense") }
            }
            // Play In-App Review and its one extra transitive artifact: proprietary (Play Core license), approved exception.
            // Exactly these artifacts at these versions, nothing else. A version bump needs a new look at what the library pulls in.
            val playCoreLicense = "https://developer.android.com/guide/playcore/license"
            listOf(
                "com.google.android.play:review:2.0.2",
                "com.google.android.play:core-common:2.0.4",
            ).forEach { coordinate ->
                val (group, artifact, version) = coordinate.split(':')
                allowDependency(group, artifact, version) { because("Approved exception (Play In-App Review); license $playCoreLicense") }
            }
        }
    }
}
