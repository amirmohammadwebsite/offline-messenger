# Keep kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.arena.offlinemessenger.**$$serializer { *; }
-keepclassmembers class com.arena.offlinemessenger.** {
    *** Companion;
}
-keepclasseswithmembers class com.arena.offlinemessenger.** {
    kotlinx.serialization.KSerializer serializer(...);
}
