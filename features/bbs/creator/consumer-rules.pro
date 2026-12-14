-keep class net.igng.bbs.feature.creator.TiptapEditorJsBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class net.igng.bbs.feature.creator.TiptapEditorJsBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep,includedescriptorclasses class net.igng.bbs.feature.creator.**$$serializer { *; }
-keepclassmembers class net.igng.bbs.feature.creator.** {
    *** Companion;
}
-keepclasseswithmembers class net.igng.bbs.feature.creator.** {
    kotlinx.serialization.KSerializer serializer(...);
}
