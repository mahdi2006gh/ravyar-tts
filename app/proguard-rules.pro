-keep class ai.onnxruntime.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class * extends com.sun.jna.Structure { *; }
-keepclassmembers class * extends com.sun.jna.Structure { public <fields>; }
-keep class com.ganji.tts.PhononTTS** { *; }
-keep class com.ganji.tts.RavyarNativeDsp { *; }
-keep class com.ganji.tts.Sonic { *; }
-dontwarn java.awt.**
-dontwarn javax.naming.**

# R8 hardening for LedaVault & internal classes
-allowaccessmodification
-repackageclasses 'r'
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
    public static int i(...);
}
