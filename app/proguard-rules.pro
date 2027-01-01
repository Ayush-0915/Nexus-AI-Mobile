# Keep Nexus AI model classes and OkHttp WebSockets intact
-keepattributes *Annotation*
-keep class okhttp3.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
