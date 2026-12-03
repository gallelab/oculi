# Oculi ProGuard / R8 rules
-keepattributes *Annotation*, InnerClasses, Signature, SourceFile, LineNumberTable

# ONNX Runtime
-dontwarn ai.onnxruntime.**
-keep class ai.onnxruntime.** { *; }

# MapLibre Native (JNI callbacks & style/source classes)
-dontwarn org.maplibre.**
-keep class org.maplibre.** { *; }

# Room Database (Entities, DAOs, Database impls)
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }
-keep class org.gallelab.oculi.data.collection.** { *; }

# Kotlinx Serialization (Manifest, PerchMapMeta, VisionHeadMeta, AudioProbesMeta)
-keepattributes *Annotation*
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keep,includedescriptorclasses class org.gallelab.oculi.**$$serializer { *; }
-keepclassmembers class org.gallelab.oculi.** {
    *** Companion;
}
-keepclasseswithmembers class org.gallelab.oculi.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class org.gallelab.oculi.ml.** { *; }
-keep class org.gallelab.oculi.download.** { *; }
-keep class org.gallelab.oculi.data.** { *; }

# CameraX & Lifecycle
-dontwarn androidx.camera.**
-keep class androidx.camera.** { *; }

# OkHttp / Coroutines
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn sun.misc.Unsafe
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# WorkManager, Test Runner & App entrypoints
-keep class androidx.work.** { *; }
-keep class * extends androidx.work.CoroutineWorker { *; }
-keep class androidx.tracing.** { *; }
-keep class androidx.test.** { *; }
-keep class androidx.lifecycle.** { *; }
-keep class androidx.savedstate.** { *; }
-keep class androidx.compose.ui.test.** { *; }
-keep class androidx.compose.ui.platform.** { *; }
-keep class androidx.compose.ui.node.** { *; }
-keep class androidx.compose.ui.unit.** { *; }
-keep class androidx.compose.runtime.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class androidx.compose.ui.semantics.** { *; }
-keep class org.gallelab.oculi.OculiApp { *; }
-keep class org.gallelab.oculi.MainActivity { *; }
-keep class org.gallelab.oculi.R$* { *; }
-keep class org.gallelab.oculi.BuildConfig { *; }
