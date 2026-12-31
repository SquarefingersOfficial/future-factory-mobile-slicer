# R8 rules for the release build (full mode: shrink, optimize, obfuscate).

# The native engine (pocketknife_jni.cpp) reaches these by name: FindClass / GetMethodID on NativeEngine$Result, PaintCall and the
# ProgressListener / LogListener callbacks (onProgress, onLog). Their names and members must survive.
-keep class de.crysxd.pocketknife.engine.** { *; }

# The plate WebView's JavaScript bridge (PlateWebView): the page calls these methods by name.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Readable crash reports: keep file names and line numbers (mapping.txt maps the obfuscated names back).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
