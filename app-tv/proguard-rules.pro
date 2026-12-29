# Preserve source lines for readable crash reports
-keepattributes SourceFile,LineNumberTable
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations
-keepattributes kotlin.Metadata

# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.cineo.**$$serializer { *; }
-keepclassmembers class com.cineo.** { *** Companion; }
-keepclasseswithmembers class com.cineo.** { kotlinx.serialization.KSerializer serializer(...); }
-keep class com.cineo.core.model.** { *; }

# Keep AndroidX / Compose / Media3 reflection hooks
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
-keep class androidx.core.content.FileProvider { *; }

# OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ZXing QR code encoder
-dontwarn com.google.zxing.**
-keep class com.google.zxing.** { *; }

# Coil
-dontwarn coil.**
-keepclassmembers class coil.** { *; }

# Suppress harmless warnings for optional Android/JVM classes
-dontwarn java.lang.invoke.**
-dontwarn javax.annotation.**
