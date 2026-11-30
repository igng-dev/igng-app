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
