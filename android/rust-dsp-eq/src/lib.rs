mod biquad;

use biquad::EqualizerPipeline;
use jni::objects::{JClass, JFloatArray, JShortArray, ReleaseMode};
use jni::sys::{jboolean, jfloat, jint};
use jni::JNIEnv;
use std::sync::{Mutex, OnceLock};

static PIPELINE: OnceLock<Mutex<EqualizerPipeline>> = OnceLock::new();

fn pipeline() -> &'static Mutex<EqualizerPipeline> {
    PIPELINE.get_or_init(|| Mutex::new(EqualizerPipeline::new(48000, 2)))
}

#[no_mangle]
pub extern "system" fn Java_com_example_playback_RustDspBridge_nativeConfigure(
    _env: JNIEnv,
    _class: JClass,
    sample_rate: jint,
    channels: jint,
) {
    if let Ok(mut guard) = pipeline().lock() {
        guard.configure(sample_rate.max(8000) as u32, channels.clamp(1, 8) as usize);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_playback_RustDspBridge_nativeUpdateParams(
    env: JNIEnv,
    _class: JClass,
    enabled: jboolean,
    gains_db: JFloatArray,
    bass_boost: jfloat,
) {
    let mut raw = [0.0f32; 5];
    if env.get_float_array_region(&gains_db, 0, &mut raw).is_err() {
        return;
    }
    let gains = [
        raw[0] as f64,
        raw[1] as f64,
        raw[2] as f64,
        raw[3] as f64,
        raw[4] as f64,
    ];
    if let Ok(mut guard) = pipeline().lock() {
        guard.update_params(enabled != 0, gains, bass_boost as f64);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_playback_RustDspBridge_nativeProcessPcm16(
    mut env: JNIEnv,
    _class: JClass,
    pcm_samples: JShortArray,
    sample_count: jint,
) {
    if sample_count <= 0 {
        return;
    }
    let count = sample_count as usize;
    if let Ok(mut elements) =
        unsafe { env.get_array_elements(&pcm_samples, ReleaseMode::CopyBack) }
    {
        let len = elements.len().min(count);
        let slice = unsafe { std::slice::from_raw_parts_mut(elements.as_ptr(), len) };
        if let Ok(mut guard) = pipeline().lock() {
            guard.process_pcm16_in_place(slice);
        }
    }
}
