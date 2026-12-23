# jsoup optional dependency
-dontwarn com.google.re2j.**
# OkHttp platform classes
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
# kotlinx.serialization models
-keep,includedescriptorclasses class app.linkbox.data.**$$serializer { *; }
-keepclassmembers class app.linkbox.data.** {
    *** Companion;
}
-keepclasseswithmembers class app.linkbox.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
# ML Kit GenAI (beta) talks to the on-device AICore service – keep it intact.
-keep class com.google.mlkit.genai.** { *; }
-keep class com.google.android.gms.internal.mlkit_genai_** { *; }
-dontwarn com.google.mlkit.genai.**
# ML Kit text recognition is partly called from native code.
-keep class com.google.mlkit.vision.text.** { *; }
-keep class com.google.android.libraries.vision.visionkit.** { *; }
-dontwarn com.google.mlkit.vision.text.**
