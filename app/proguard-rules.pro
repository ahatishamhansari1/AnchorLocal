# Llamatik JNI bridge classes
-keep class com.llamatik.library.** { *; }
-keep interface com.llamatik.library.platform.GenStream { *; }
-keepclassmembers class * implements com.llamatik.library.platform.GenStream { *; }

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.anchorlocal.**$$serializer { *; }
-keepclassmembers class com.anchorlocal.** {
    *** Companion;
}
