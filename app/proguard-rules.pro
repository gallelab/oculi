# Oculi ProGuard / R8 rules
-keepattributes *Annotation*, InnerClasses
-dontwarn ai.onnxruntime.**
-keep class ai.onnxruntime.** { *; }
