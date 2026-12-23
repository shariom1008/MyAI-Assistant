
package com.example.myaiassistant

import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

@UnstableApi
class VoiceEnhancementAudioProcessor(
    private val bassDb: Float = 0f,
    private val midDb: Float = 0f,
    private val trebleDb: Float = 0f
) : BaseAudioProcessor() {

    private var sampleRate = 44100
    private var channels = 2

    private var lowState = FloatArray(2)
    private var highState = FloatArray(2)
    private var envelope = FloatArray(2)
    private var compressorGain = FloatArray(2)

    private var lowAlpha = 0.04f
    private var highAlpha = 0.35f

    private val bassGain = dbToGain(bassDb)
    private val midGain = dbToGain(midDb)
    private val trebleGain = dbToGain(trebleDb)

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat
    ): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != AudioProcessor.ENCODING_PCM_16BIT ||
            inputAudioFormat.sampleRate <= 0 ||
            inputAudioFormat.channelCount <= 0
        ) {
            return AudioProcessor.AudioFormat.NOT_SET
        }

        sampleRate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount

        lowAlpha = (1f - exp((-2.0 * PI * 250.0 / sampleRate).toFloat()))
        highAlpha = (1f - exp((-2.0 * PI * 3000.0 / sampleRate).toFloat()))

        lowState = FloatArray(channels)
        highState = FloatArray(channels)
        envelope = FloatArray(channels)
        compressorGain = FloatArray(channels) { 1f }

        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes <= 0) return

        val output = replaceOutputBuffer(bytes)
        inputBuffer.order(ByteOrder.nativeOrder())

        while (inputBuffer.remaining() >= 2) {
            val channel = (inputBuffer.position() / 2) % channels
            val input = inputBuffer.short / 32768f

            lowState[channel] += lowAlpha * (input - lowState[channel])
            highState[channel] += highAlpha * (input - highState[channel])

            val low = lowState[channel]
            val high = input - highState[channel]
            val mid = input - low - high

            var processed =
                low * bassGain +
                mid * midGain +
                high * trebleGain

            // Gentle voice compressor
            val level = abs(processed)
            val attack = 0.25f
            val release = 0.015f
            val smoothing = if (level > envelope[channel]) attack else release

            envelope[channel] +=
                smoothing * (level - envelope[channel])

            val threshold = 0.72f
            val ratio = 3f

            val targetGain = if (envelope[channel] > threshold) {
                val compressed =
                    threshold + (envelope[channel] - threshold) / ratio
                compressed / envelope[channel].coerceAtLeast(0.0001f)
            } else {
                1f
            }

            compressorGain[channel] +=
                0.12f * (targetGain - compressorGain[channel])

            processed *= compressorGain[channel]

            // Soft clipping to reduce harsh peaks
            processed = processed / (1f + abs(processed) * 0.15f)
            processed = processed.coerceIn(-1f, 1f)

            output.putShort(
                (processed * 32767f).roundToInt().toShort()
            )
        }

        inputBuffer.position(inputBuffer.limit())
        output.flip()
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        lowState.fill(0f)
        highState.fill(0f)
        envelope.fill(0f)
        compressorGain.fill(1f)
    }

    override fun onReset() {
        lowState = FloatArray(2)
        highState = FloatArray(2)
        envelope = FloatArray(2)
        compressorGain = FloatArray(2)
    }

    private fun dbToGain(db: Float): Float {
        return 10f.pow(db / 20f)
    }

    private fun Float.pow(power: Float): Float {
        return kotlin.math.pow(this, power)
    }
}
