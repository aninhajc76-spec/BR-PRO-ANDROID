# libVLC uses JNI/reflection to bind media engine classes. Keep these names
# while allowing the rest of the app to be shrunk by R8.
-keep class org.videolan.libvlc.** { *; }
-keep class org.videolan.medialibrary.** { *; }
-keepattributes Signature,RuntimeVisibleAnnotations,RuntimeInvisibleAnnotations,*Annotation*
