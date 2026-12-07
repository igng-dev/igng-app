-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep,includedescriptorclasses class net.igng.ink.**$$serializer { *; }
-keepclassmembers class net.igng.ink.** {
    *** Companion;
}
-keepclasseswithmembers class net.igng.ink.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class * extends androidx.room.RoomDatabase {
    void <init>();
}
-keep class net.igng.ink.core.data.InkOfflineDownloadWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
