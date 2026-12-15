package com.example.playback

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import com.example.data.model.EqualizerSettings

/**
 * Manages Android system hardware AudioFX (Equalizer + BassBoost) bound to ExoPlayer's audioSessionId.
 * Works alongside QwstursEqualizerAudioProcessor and safely handles devices without AudioFX support.
 */
class SystemAudioFxController {

    private var systemEqualizer: Equalizer? = null
    private var systemBassBoost: BassBoost? = null
    private var attachedSessionId: Int = 0
    private var latestSettings: EqualizerSettings = EqualizerSettings()

    @Synchronized
    fun attachToSession(audioSessionId: Int) {
        if (audioSessionId <= 0 || audioSessionId == attachedSessionId) return
        release()
        attachedSessionId = audioSessionId
        runCatching {
            systemEqualizer = Equalizer(0, audioSessionId)
            systemBassBoost = BassBoost(0, audioSessionId)
        }
        applySettings(latestSettings)
    }

    @Synchronized
    fun applySettings(settings: EqualizerSettings) {
        latestSettings = settings
        // Always update the primary Rust/Biquad PCM DSP pipeline
        RustDspBridge.updateParams(
            enabled = settings.enabled,
            gainsDb = settings.bandGainsDb,
            bassBoostStrength = settings.bassBoostStrength
        )

        // Optionally synchronize Android system AudioFX when enabled for external/hardware EQ
        val applyHardwareFx = settings.enabled && settings.useSystemFx
        runCatching {
            systemEqualizer?.let { eq ->
                eq.enabled = applyHardwareFx
                if (applyHardwareFx) {
                    val bands = eq.numberOfBands.toInt()
                    val range = eq.bandLevelRange
                    val minMb = range[0].toInt()
                    val maxMb = range[1].toInt()
                    for (b in 0 until bands) {
                        val mappedIdx = ((b.toFloat() / bands.coerceAtLeast(1)) * settings.bandGainsDb.size)
                            .toInt()
                            .coerceIn(0, settings.bandGainsDb.lastIndex)
                        val targetMb = (settings.bandGainsDb[mappedIdx] * 100f)
                            .toInt()
                            .coerceIn(minMb, maxMb)
                        eq.setBandLevel(b.toShort(), targetMb.toShort())
                    }
                }
            }
            systemBassBoost?.let { bb ->
                bb.enabled = applyHardwareFx && settings.bassBoostStrength > 0.01f
                if (bb.enabled && bb.strengthSupported) {
                    bb.setStrength((settings.bassBoostStrength * 1000f).toInt().coerceIn(0, 1000).toShort())
                }
            }
        }
    }

    fun currentAudioSessionId(): Int = attachedSessionId

    @Synchronized
    fun release() {
        runCatching { systemEqualizer?.release() }
        runCatching { systemBassBoost?.release() }
        systemEqualizer = null
        systemBassBoost = null
        attachedSessionId = 0
    }
}
