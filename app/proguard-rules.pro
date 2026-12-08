# JNI: native code looks these up by name.
-keep class com.futurix.jarvis.models.LlamaBridge { *; }
-keep interface com.futurix.jarvis.models.TokenSink { *; }
-keepclassmembers class * implements com.futurix.jarvis.models.TokenSink { *; }
# Tink (used by androidx.security.crypto) reads protobuf fields reflectively.
-keepclassmembers class * extends com.google.crypto.tink.shaded.protobuf.GeneratedMessageLite { <fields>; }
-dontwarn com.google.errorprone.annotations.**
