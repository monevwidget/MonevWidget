# Keep Kotlinx Serialization runtime & generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class id.monev.widget.domain.model.**$$serializer { *; }
-keepclassmembers class id.monev.widget.domain.model.** {
    *** Companion;
}
-keepclasseswithmembers class id.monev.widget.domain.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Preserve coroutine debug/probing noise avoidance in release R8
-dontwarn kotlinx.coroutines.**
