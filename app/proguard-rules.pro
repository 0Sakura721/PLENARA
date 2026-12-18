# PLENARA v0.7.0 R8 rules (debug buildType: minify + shrinkResources).
# Deliberately conservative: correctness over maximum shrinkage. The app
# uses reflection in a few load-bearing places (Room *_Impl lookup,
# AndroidViewModelFactory constructor lookup, coroutines Main dispatcher
# ServiceLoader), so those surfaces are kept wholesale. UI composables are
# only referenced statically and may be shrunk/obfuscated normally.

# Kotlin metadata / annotations / generics signatures.
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-dontwarn kotlin.**
-keep class kotlin.Metadata { *; }

# Coroutines: Main dispatcher is discovered via ServiceLoader
# (META-INF/services), so names must survive.
-keep class kotlinx.coroutines.** { *; }
-keep interface kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# Compose runtime / ui / material3 (broad, per v0.7.0 perf-core scope).
-keep class androidx.compose.** { *; }
-keep interface androidx.compose.** { *; }
-dontwarn androidx.compose.**

# Room runtime + generated implementations (looked up reflectively as
# <Database>_Impl / <Dao>_Impl in the data package, kept below).
-keep class androidx.room.** { *; }
-keep interface androidx.room.** { *; }
-dontwarn androidx.room.**
-keep class androidx.sqlite.** { *; }
-keep interface androidx.sqlite.** { *; }

# Lifecycle: AndroidViewModelFactory reflectively constructs the
# ViewModel via its (Application) constructor.
-keep class androidx.lifecycle.** { *; }
-keep interface androidx.lifecycle.** { *; }
-dontwarn androidx.lifecycle.**

# DataStore preferences.
-keep class androidx.datastore.** { *; }
-keep interface androidx.datastore.** { *; }
-dontwarn androidx.datastore.**

# OkHttp / okio, including optional platform integrations.
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }
-keep class okio.** { *; }
-keep interface okio.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# org.json ships with the platform; keep names stable for safety.
-keep class org.json.** { *; }
-dontwarn org.json.**

# App code with reflective / generated / serialization-adjacent surfaces:
# Room entities, DAOs, database + *_Impl, preferences/config JSON models,
# agent parsers and network DTOs. Kept broadly on purpose.
-keep class com.plenara.app.data.** { *; }
-keep interface com.plenara.app.data.** { *; }
-keep class com.plenara.app.agent.** { *; }
-keep interface com.plenara.app.agent.** { *; }
-keep class com.plenara.app.net.** { *; }
-keep interface com.plenara.app.net.** { *; }

# ViewModel is constructed reflectively by AndroidViewModelFactory.
-keep class com.plenara.app.PlenaraViewModel { *; }
-keep class com.plenara.app.BalanceState { *; }
-keep class com.plenara.app.MainActivity { *; }

# Standard enum / WebView safety nets (no-ops if unused).
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
