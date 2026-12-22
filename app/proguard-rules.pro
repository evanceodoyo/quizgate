# kotlinx.serialization: keep generated serializers for the deck format and pending changes.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class dev.quizgate.app.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class dev.quizgate.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
