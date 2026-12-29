# Keep kotlinx.serialization DTOs for Drive sync
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.prem.callarchive.data.drive.**$$serializer { *; }
-keepclassmembers class com.prem.callarchive.data.drive.** {
    *** Companion;
}
-keepclasseswithmembers class com.prem.callarchive.data.drive.** {
    kotlinx.serialization.KSerializer serializer(...);
}
