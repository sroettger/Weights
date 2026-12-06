-keepattributes *Annotation*,InnerClasses,Signature,RuntimeVisibleAnnotations
-dontnote kotlinx.serialization.AnnotationsKt

# Keep kotlinx.serialization generated serializers
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.tsuro.weights.**$$serializer { *; }
-keepclassmembers class com.tsuro.weights.** {
    *** Companion;
}
-keepclasseswithmembers class com.tsuro.weights.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Room entities & database implementation
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }

# Keep WorkManager CoroutineWorker entry points
-keep class com.tsuro.weights.data.CloudSyncWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# OkHttp / Okio platform warnings
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
