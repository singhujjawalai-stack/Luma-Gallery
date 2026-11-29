# Add project specific ProGuard rules here.

# TensorFlow Lite talks to its native library through JNI and reflection.
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**
