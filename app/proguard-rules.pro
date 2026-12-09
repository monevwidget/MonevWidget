# Keep Kotlinx Serialization runtime & generated serializers
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Preserve generated serializers for domain models, contracts, and remote DTOs
-keep,includedescriptorclasses class id.monev.widget.domain.model.**$$serializer { *; }
-keepclassmembers class id.monev.widget.domain.model.** {
    *** Companion;
}
-keepclasseswithmembers class id.monev.widget.domain.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class id.monev.widget.domain.repository.**$$serializer { *; }
-keepclassmembers class id.monev.widget.domain.repository.** {
    *** Companion;
}
-keepclasseswithmembers class id.monev.widget.domain.repository.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class id.monev.widget.data.remote.**$$serializer { *; }
-keepclassmembers class id.monev.widget.data.remote.** {
    *** Companion;
}
-keepclasseswithmembers class id.monev.widget.data.remote.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Reflective instantiation for RoomDatabase generated *_Impl subclasses (e.g., WorkManager WorkDatabase_Impl)
-keep class * extends androidx.room.RoomDatabase {
    public <init>();
}
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>();
}

# Reflective instantiation for Glance ActionCallback and WorkManager Workers
-keep class * extends androidx.glance.appwidget.action.ActionCallback {
    public <init>();
}
-keep class id.monev.widget.widget.RefreshWidgetActionCallback {
    public <init>();
}
-keep class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Suppress harmless optional platform/runtime reference warnings under R8 full mode
-dontwarn com.google.crypto.tink.**
-dontwarn kotlinx.coroutines.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**
