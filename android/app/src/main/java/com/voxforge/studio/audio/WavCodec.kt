package com.voxforge.studio.audio

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

data class AudioBuffer(
    val samples: FloatArray, // mono float32 in [-1f, 1f]
    val sampleRate: Int,
)

data class StereoBuffer(
    val left: FloatArray,
    val right: FloatArray,
    val sampleRate: Int,
) {
    val frameCount: Int get() = left.size
    val durationSec: Float get() = if (sampleRate > 0) left.size.toFloat() / sampleRate else 0f
}

object WavCodec {
    fun decodeFile(file: File): AudioBuffer = decodeBytes(file.readBytes())

    fun decodeBytes(bytes: ByteArray): AudioBuffer {
        require(bytes.size >= 44) { "Invalid WAV data (too short: ${bytes.size} bytes)." }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val riff = String(bytes, 0, 4, Charsets.US_ASCII)
        val wave = String(bytes, 8, 4, Charsets.US_ASCII)
        require(riff == "RIFF" && wave == "WAVE") { "Unsupported audio format (expected RIFF/WAVE)." }

        var offset = 12
        var audioFormat = 1
        var channels = 1
        var sampleRate = 24000
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(offset + 4)
            val payloadStart = offset + 8
            if (id == "fmt " && payloadStart + 16 <= bytes.size) {
                audioFormat = buf.getShort(payloadStart).toInt() and 0xFFFF
                channels = (buf.getShort(payloadStart + 2).toInt() and 0xFFFF).coerceAtLeast(1)
                sampleRate = buf.getInt(payloadStart + 4).coerceAtLeast(8000)
                bitsPerSample = buf.getShort(payloadStart + 14).toInt() and 0xFFFF
            } else if (id == "data") {
                dataOffset = payloadStart
                dataSize = if (chunkSize <= 0 || payloadStart + chunkSize > bytes.size) {
                    bytes.size - payloadStart
                } else {
                    chunkSize
                }
                break
            }
            val step = 8 + chunkSize + (chunkSize and 1)
            if (step <= 8) break
            offset += step
        }

        require(dataOffset >= 0 && dataSize > 0) { "WAV file has no audio data chunk." }
        val bytesPerSample = (bitsPerSample / 8).coerceAtLeast(1)
        val totalFrames = dataSize / (bytesPerSample * channels)
        val mono = FloatArray(totalFrames)

        var pos = dataOffset
        for (i in 0 until totalFrames) {
            var acc = 0f
            for (ch in 0 until channels) {
                val sample = when {
                    audioFormat == 3 && bitsPerSample == 32 && pos + 4 <= bytes.size ->
                        buf.getFloat(pos)
                    bitsPerSample == 16 && pos + 2 <= bytes.size ->
                        buf.getShort(pos) / 32768f
                    bitsPerSample == 24 && pos + 3 <= bytes.size -> {
                        val b0 = bytes[pos].toInt() and 0xFF
                        val b1 = bytes[pos + 1].toInt() and 0xFF
                        val b2 = bytes[pos + 2].toInt()
                        val v = (b2 shl 16) or (b1 shl 8) or b0
                        v / 8388608f
                    }
                    bitsPerSample == 32 && pos + 4 <= bytes.size ->
                        buf.getInt(pos) / 2147483648f
                    bitsPerSample == 8 && pos < bytes.size ->
                        ((bytes[pos].toInt() and 0xFF) - 128) / 128f
                    else -> 0f
                }
                acc += sample
                pos += bytesPerSample
            }
            mono[i] = (acc / channels).coerceIn(-1f, 1f)
        }
        return AudioBuffer(mono, sampleRate)
    }

    fun encodeStereoToFile(buffer: StereoBuffer, file: File) {
        file.parentFile?.mkdirs()
        file.writeBytes(encodeStereo(buffer))
    }

    fun encodeStereo(buffer: StereoBuffer): ByteArray {
        val frames = buffer.frameCount
        val channels = 2
        val bitsPerSample = 16
        val byteRate = buffer.sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val dataSize = frames * blockAlign

        val out = ByteArrayOutputStream(44 + dataSize)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(channels.toShort())
        header.putInt(buffer.sampleRate)
        header.putInt(byteRate)
        header.putShort(blockAlign.toShort())
        header.putShort(bitsPerSample.toShort())
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)
        out.write(header.array())

        val data = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val l = (buffer.left[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
            val r = (buffer.right[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
            data.putShort(l)
            data.putShort(r)
        }
        out.write(data.array())
        return out.toByteArray()
    }
}
