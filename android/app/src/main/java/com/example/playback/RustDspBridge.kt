package com.example.playback

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Bridge to the Rust DSP equalizer crate (libqwsturs_dsp_eq.so).
 * Automatically loads the native Rust library if built with cargo-ndk into jniLibs;
 * otherwise runs an identical zero-allocation 5-band biquad + bass boost DSP pipeline in Kotlin.
 */
object RustDspBridge {

    val BAND_FREQUENCIES_HZ = floatArrayOf(60f, 230f, 910f, 3600f, 14000f)
    val BAND_LABELS = listOf("60 Гц", "230 Гц", "910 Гц", "3.6 кГц", "14 кГц")
    private const val BASS_BOOST_FREQ_HZ = 80.0

    val isNativeRustLoaded: Boolean = runCatching {
        System.loadLibrary("qwsturs_dsp_eq")
        true
    }.getOrDefault(false)

    private val fallbackEngine = KotlinBiquadPipeline()

    @Volatile
    var isEffectActive: Boolean = false
        private set

    @JvmStatic
    private external fun nativeConfigure(sampleRate: Int, channels: Int)

    @JvmStatic
    private external fun nativeUpdateParams(enabled: Boolean, gainsDb: FloatArray, bassBoost: Float)

    @JvmStatic
    private external fun nativeProcessPcm16(samples: ShortArray, sampleCount: Int)

    @Synchronized
    fun configure(sampleRate: Int, channels: Int) {
        if (isNativeRustLoaded) {
            runCatching { nativeConfigure(sampleRate, channels) }
        } else {
            fallbackEngine.configure(sampleRate, channels)
        }
    }

    @Synchronized
    fun updateParams(enabled: Boolean, gainsDb: List<Float>, bassBoostStrength: Float) {
        val arr = FloatArray(5) { idx -> (gainsDb.getOrNull(idx) ?: 0f).coerceIn(-12f, 12f) }
        val bass = bassBoostStrength.coerceIn(0f, 1f)
        isEffectActive = enabled && (bass > 0.01f || arr.any { abs(it) >= 0.05f })
        if (isNativeRustLoaded) {
            runCatching { nativeUpdateParams(enabled, arr, bass) }
        } else {
            fallbackEngine.updateParams(enabled, arr, bass)
        }
    }

    @Synchronized
    fun processPcm16(samples: ShortArray, sampleCount: Int) {
        if (sampleCount <= 0) return
        if (isNativeRustLoaded) {
            runCatching { nativeProcessPcm16(samples, sampleCount) }
        } else {
            fallbackEngine.processPcm16InPlace(samples, sampleCount)
        }
    }

    private class BiquadBand(channels: Int) {
        private var b0 = 1.0
        private var b1 = 0.0
        private var b2 = 0.0
        private var a1 = 0.0
        private var a2 = 0.0
        private var z1 = DoubleArray(channels.coerceAtLeast(1))
        private var z2 = DoubleArray(channels.coerceAtLeast(1))

        fun reset(channels: Int) {
            val ch = channels.coerceIn(1, 8)
            z1 = DoubleArray(ch)
            z2 = DoubleArray(ch)
        }

        fun setIdentity() {
            b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0
        }

        fun setPeaking(sampleRate: Double, freq: Double, q: Double, gainDb: Double) {
            if (abs(gainDb) < 0.01 || freq >= sampleRate * 0.48) {
                setIdentity(); return
            }
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freq / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha / a
            b0 = (1.0 + alpha * a) / a0
            b1 = (-2.0 * cosW0) / a0
            b2 = (1.0 - alpha * a) / a0
            a1 = (-2.0 * cosW0) / a0
            a2 = (1.0 - alpha / a) / a0
        }

        fun setLowShelf(sampleRate: Double, freq: Double, gainDb: Double) {
            if (abs(gainDb) < 0.01 || freq >= sampleRate * 0.48) {
                setIdentity(); return
            }
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freq / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / 2.0 * sqrt(max(0.01, (a + 1.0 / a) * (1.0 / 0.85 - 1.0) + 2.0))
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
            b0 = (a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)) / a0
            b1 = (2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)) / a0
            b2 = (a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)) / a0
            a1 = (-2.0 * ((a - 1.0) + (a + 1.0) * cosW0)) / a0
            a2 = ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0
        }

        fun setHighShelf(sampleRate: Double, freq: Double, gainDb: Double) {
            if (abs(gainDb) < 0.01 || freq >= sampleRate * 0.48) {
                setIdentity(); return
            }
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freq / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / 2.0 * sqrt(max(0.01, (a + 1.0 / a) * (1.0 / 0.85 - 1.0) + 2.0))
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
            b0 = (a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)) / a0
            b1 = (-2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)) / a0
            b2 = (a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)) / a0
            a1 = (2.0 * ((a - 1.0) - (a + 1.0) * cosW0)) / a0
            a2 = ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0
        }

        fun process(ch: Int, input: Double): Double {
            val out = b0 * input + z1[ch]
            z1[ch] = b1 * input - a1 * out + z2[ch]
            z2[ch] = b2 * input - a2 * out
            return out
        }
    }

    private class KotlinBiquadPipeline {
        private var sampleRate = 48000.0
        private var channels = 2
        private var enabled = false
        private var gainsDb = FloatArray(5)
        private var bassBoost = 0f
        private val bands = Array(5) { BiquadBand(2) }
        private val bassFilter = BiquadBand(2)

        fun configure(sr: Int, ch: Int) {
            sampleRate = sr.coerceAtLeast(8000).toDouble()
            channels = ch.coerceIn(1, 8)
            bands.forEach { it.reset(channels) }
            bassFilter.reset(channels)
            recompute()
        }

        fun updateParams(isEnabled: Boolean, gains: FloatArray, bass: Float) {
            enabled = isEnabled
            gainsDb = gains.copyOf()
            bassBoost = bass
            recompute()
        }

        private fun recompute() {
            bands[0].setLowShelf(sampleRate, BAND_FREQUENCIES_HZ[0].toDouble(), gainsDb[0].toDouble())
            bands[1].setPeaking(sampleRate, BAND_FREQUENCIES_HZ[1].toDouble(), 1.15, gainsDb[1].toDouble())
            bands[2].setPeaking(sampleRate, BAND_FREQUENCIES_HZ[2].toDouble(), 1.15, gainsDb[2].toDouble())
            bands[3].setPeaking(sampleRate, BAND_FREQUENCIES_HZ[3].toDouble(), 1.15, gainsDb[3].toDouble())
            bands[4].setHighShelf(sampleRate, BAND_FREQUENCIES_HZ[4].toDouble(), gainsDb[4].toDouble())
            bassFilter.setLowShelf(sampleRate, BASS_BOOST_FREQ_HZ, bassBoost * 9.0)
        }

        fun processPcm16InPlace(samples: ShortArray, count: Int) {
            if (!enabled || channels <= 0) return
            val chCount = channels
            val applyBass = bassBoost > 0.01f
            for (i in 0 until count) {
                val ch = i % chCount
                var x = samples[i].toDouble() / 32768.0
                for (b in 0 until 5) {
                    x = bands[b].process(ch, x)
                }
                if (applyBass) {
                    x = bassFilter.process(ch, x)
                }
                if (abs(x) > 0.92) {
                    x = tanh(x * 1.05) * 0.98
                }
                samples[i] = (x * 32767.0).coerceIn(-32768.0, 32767.0).toInt().toShort()
            }
        }
    }
}
