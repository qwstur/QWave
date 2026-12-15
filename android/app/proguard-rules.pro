# Keep JNI bridge methods for optional Rust DSP native library
-keep class com.example.playback.RustDspBridge {
    native <methods>;
    public static <methods>;
}

# Keep WorkManager custom CoroutineWorker
-keep class com.example.sync.CloudSyncWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Keep Media3 foreground service
-keep class com.example.playback.QwstursPlaybackService { *; }

# Preserve source line numbers for readable crash diagnostics
-keepattributes SourceFile,LineNumberTable
