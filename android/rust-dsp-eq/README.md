# qwsturs_dsp_eq — Rust Audio DSP Pipeline for Android

5-полосный биквадратный эквалайзер (60 Гц, 230 Гц, 910 Гц, 3.6 кГц, 14 кГц) + Bass Boost (80 Гц) с мягким лимитером (`tanh`) для PCM-16 аудиопотока Jetpack Media3.

## Сборка нативных `.so` библиотек для Android

```bash
rustup target add aarch64-linux-android armv7-linux-androideabi
cargo install cargo-ndk
cd rust-dsp-eq
cargo ndk -t arm64-v8a -t armeabi-v7a -o ../app/src/main/jniLibs build --release
```

После сборки `RustDspBridge` автоматически подгрузит `libqwsturs_dsp_eq.so` при запуске плеера. Если `.so` не собран (например, при быстрой облачной сборке Gradle), приложение прозрачно использует идентичный встроенный биквадратный DSP-конвейер на Kotlin + системный `android.media.audiofx.Equalizer`.
