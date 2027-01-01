# Onda Launcher R8 / ProGuard Rules
# Keep shrinking + obfuscation enabled, but disable aggressive bytecode
# optimizations that can break startup on Compose / DataStore / ML Kit.
-dontoptimize

# ---------------------------------------------------------------------------
# 1. Rust Native JNI Bridge (CRITICAL)
# libonda_engine.so exports C symbols matching exact package, class, and
# method names: Java_com_example_engine_OndaNativeBridge_<methodName>.
# Renaming or stripping these would break every JNI call at runtime.
# ---------------------------------------------------------------------------
-keep class com.example.engine.OndaNativeBridge { *; }

# Keep any native methods declared elsewhere as well.
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# ---------------------------------------------------------------------------
# 2. Android Manifest Entry Points & ViewModels (instantiated via reflection)
# ---------------------------------------------------------------------------
-keep public class com.example.MainActivity
-keep public class com.example.data.OndaMediaListenerService
-keep class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}
-keep class * extends androidx.lifecycle.ViewModel {
    public <init>();
}
-keep class com.example.model.** { *; }

# ---------------------------------------------------------------------------
# 3. Kotlin Metadata / Coroutines / DataStore
# ---------------------------------------------------------------------------
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keepclassmembers class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepclassmembers class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# ---------------------------------------------------------------------------
# 4. DataStore, Coil, ML Kit & Startup InitProviders (run BEFORE MainActivity!)
# ---------------------------------------------------------------------------
-keep class androidx.datastore.** { *; }
-keep class androidx.startup.** { *; }
-keep class androidx.work.** { *; }
-keep class androidx.room.** { *; }
-keep class androidx.sqlite.** { *; }
-keep class androidx.emoji2.** { *; }
-keep class androidx.lifecycle.** { *; }
-keep class androidx.profileinstaller.** { *; }
-keep class com.google.mlkit.** { *; }
-keep class com.google.firebase.** { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
-keep class com.google.android.gms.** { *; }
-keep class com.google.android.datatransport.** { *; }
-keep class coil.** { *; }
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn okhttp3.**
-dontwarn okio.**

# ---------------------------------------------------------------------------
# 5. Clean Release Stack Traces (without leaking local source paths)
# ---------------------------------------------------------------------------
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ---------------------------------------------------------------------------
# 6. Strip verbose Android debug/verbose logs in release builds
# ---------------------------------------------------------------------------
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
}
