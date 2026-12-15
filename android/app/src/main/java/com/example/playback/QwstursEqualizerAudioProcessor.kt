package com.example.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Media3 BaseAudioProcessor inserting the Rust/Biquad 5-band Equalizer + Bass Boost
 * directly into ExoPlayer's real-time PCM audio sink pipeline.
 */
@OptIn(UnstableApi::class)
class QwstursEqualizerAudioProcessor : BaseAudioProcessor() {

    private var scratchBuffer = ShortArray(4096)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        RustDspBridge.configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remainingBytes = inputBuffer.remaining()
        if (remainingBytes <= 0) return

        // Zero-lock bulk pass-through when equalizer is disabled or flat
        if (!RustDspBridge.isEffectActive) {
            val out = replaceOutputBuffer(remainingBytes)
            out.put(inputBuffer)
            out.flip()
            return
        }

        val sampleCount = remainingBytes / 2
        if (scratchBuffer.size < sampleCount) {
            scratchBuffer = ShortArray(sampleCount)
        }

        val slice = inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until sampleCount) {
            scratchBuffer[i] = slice.short
        }

        RustDspBridge.processPcm16(scratchBuffer, sampleCount)

        val out = replaceOutputBuffer(remainingBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until sampleCount) {
            out.putShort(scratchBuffer[i])
        }
        out.flip()
    }
}
