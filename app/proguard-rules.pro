# Preserve MediaPipe Tasks Vision JNI callbacks & native protobufs
-keep class com.google.mediapipe.** { *; }
-dontwarn com.google.mediapipe.**

# Preserve Room generated DAOs and database implementations
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Preserve CameraX classes used via reflection
-keep class androidx.camera.** { *; }
