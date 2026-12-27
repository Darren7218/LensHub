# Keep kotlinx.serialization serializers & classes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.lenshub.domain.model.**$$serializer { *; }
-keepclassmembers class com.lenshub.domain.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.lenshub.domain.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.lenshub.data.**$$serializer { *; }
-keepclassmembers class com.lenshub.data.** {
    *** Companion;
}
-keepclasseswithmembers class com.lenshub.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.lenshub.data.network.**$$serializer { *; }
-keep,includedescriptorclasses class com.lenshub.data.crypto.**$$serializer { *; }
