# kotlinx.serialization: conserva los serializadores generados
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.jamonete.coquus.** {
    *** Companion;
}
-keepclasseswithmembers class com.jamonete.coquus.** {
    kotlinx.serialization.KSerializer serializer(...);
}
