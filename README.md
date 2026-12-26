# Pinpoint (Phase 1 MVP)

Fully offline, privacy-first Android semantic file search powered by EmbeddingGemma 2 via LiteRT-LM.

## Setup & Run on Device

1. Open `/home/papan/Desktop/Projects/Pinpoint` in Android Studio (AGP 8.7+, JDK 17).
2. Connect an `arm64-v8a` Android device (Android 10+ / API 29+) and run `:app`.
3. Push the quantized EmbeddingGemma 2 `.litertlm` model to app-private storage (never bundle inside the APK):
   ```bash
   adb shell mkdir -p /sdcard/Android/data/com.pinpoint.app/files/models
   adb push embeddinggemma-2-740m.litertlm /sdcard/Android/data/com.pinpoint.app/files/models/
   ```
4. Open Settings in Pinpoint, tap **Add Folder** (e.g., `Downloads`, `Documents`, `DCIM`), and wait for incremental background indexing to finish.
5. Verify LiteRT-LM SDK signatures in `LiteRtLmEmbedder.kt` if using a newer `litertlm-android` version than `0.20.1`.
