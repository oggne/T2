# ProGuard / R8 rules for T2 Retail Visor («Мне нужна твоя одежда»)

-keepattributes SourceFile,LineNumberTable
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# App models, enums, and persistence structures
-keep class com.retail.shelf.domain.model.** { *; }
-keep class com.retail.shelf.domain.game.** { *; }
-keep class com.retail.shelf.domain.manager.** { *; }
-keep class com.retail.shelf.data.navigation.** { *; }

# LiteRT / TensorFlow Lite & GPU delegate
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**

# ML Kit (Barcode & OCR)
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.mlkit.**

# CameraX
-keep class androidx.camera.** { *; }
-dontwarn androidx.camera.**

# Hilt / Dagger
-keep class dagger.hilt.** { *; }
-keep class * extends dagger.hilt.android.internal.managers.ViewComponentManager$FragmentContextWrapper { *; }

# ONNX Runtime (SKU-110K shelf detector)
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**
