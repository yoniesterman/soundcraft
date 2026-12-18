# Keep Shizuku UserService and AIDL Parcelables intact
-keep class com.example.shizuku.AudioControlService { *; }
-keep class com.example.audio.** { *; }
-keepattributes *Annotation*
