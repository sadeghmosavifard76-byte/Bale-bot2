package com.example.data.local

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val TAG = "OggOpusTranscoder"

data class PcmAudioSpec(
    val sampleRate: Int = 24_000,
    val channels: Int = 1,
    val bitsPerSample: Int = 16
)

/**
 * Handles Gemini PCM audio parsing/resampling/WAV-header wrapping and converts PCM/WAV/MP3 audio
 * into real OGG/Opus (`.ogg`, `OggS` magic bytes) so Bale renders outgoing voice notes as native playable voices.
 */
object OggOpusAudioTranscoder {

    private val RATE_REGEX = Regex("""rate\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val CHANNELS_REGEX = Regex("""channels?\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)

    fun parsePcmSpec(mimeType: String?): PcmAudioSpec {
        val lower = mimeType.orEmpty().lowercase()
        val rate = RATE_REGEX.find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it in 8_000..96_000 } ?: 24_000
        val channels = CHANNELS_REGEX.find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it in 1..2 } ?: 1
        return PcmAudioSpec(sampleRate = rate, channels = channels, bitsPerSample = 16)
    }

    fun hasOggMagic(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 'O'.code.toByte() &&
            bytes[1] == 'g'.code.toByte() &&
            bytes[2] == 'g'.code.toByte() &&
            bytes[3] == 'S'.code.toByte()

    fun hasWavMagic(bytes: ByteArray): Boolean =
        bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() &&
            bytes[11] == 'E'.code.toByte()

    fun hasMp3Magic(bytes: ByteArray): Boolean {
        if (bytes.size < 3) return false
        val isId3 = bytes[0] == 'I'.code.toByte() && bytes[1] == 'D'.code.toByte() && bytes[2] == '3'.code.toByte()
        val isSync = (bytes[0].toInt() and 0xFF) == 0xFF && ((bytes[1].toInt() and 0xE0) == 0xE0)
        return isId3 || isSync
    }

    fun hasKnownAudioMagic(bytes: ByteArray): Boolean =
        hasWavMagic(bytes) || hasOggMagic(bytes) || hasMp3Magic(bytes)

    /**
     * Wraps raw signed 16-bit little-endian PCM bytes with a strict 44-byte RIFF/WAVE header.
     */
    fun wrapPcm16ToWav(
        pcmBytes: ByteArray,
        sampleRate: Int = 24_000,
        channels: Int = 1,
        bitsPerSample: Int = 16
    ): ByteArray {
        val safePcmSize = pcmBytes.size - (pcmBytes.size % (channels * (bitsPerSample / 8)))
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val chunkSize = 36 + safePcmSize
        val out = ByteArray(44 + safePcmSize)

        fun putAscii(offset: Int, text: String) {
            for (i in text.indices) out[offset + i] = text[i].code.toByte()
        }
        fun putIntLE(offset: Int, v: Int) {
            out[offset] = (v and 0xFF).toByte()
            out[offset + 1] = ((v ushr 8) and 0xFF).toByte()
            out[offset + 2] = ((v ushr 16) and 0xFF).toByte()
            out[offset + 3] = ((v ushr 24) and 0xFF).toByte()
        }
        fun putShortLE(offset: Int, v: Int) {
            out[offset] = (v and 0xFF).toByte()
            out[offset + 1] = ((v ushr 8) and 0xFF).toByte()
        }

        putAscii(0, "RIFF")
        putIntLE(4, chunkSize)
        putAscii(8, "WAVE")
        putAscii(12, "fmt ")
        putIntLE(16, 16)
        putShortLE(20, 1) // PCM
        putShortLE(22, channels)
        putIntLE(24, sampleRate)
        putIntLE(28, byteRate)
        putShortLE(32, blockAlign)
        putShortLE(34, bitsPerSample)
        putAscii(36, "data")
        putIntLE(40, safePcmSize)
        if (safePcmSize > 0) {
            System.arraycopy(pcmBytes, 0, out, 44, safePcmSize)
        }
        return out
    }

    /** Extracts PCM16 bytes and sample rate/channels from a standard RIFF/WAVE payload. */
    fun extractPcmFromWav(wavBytes: ByteArray): Pair<ByteArray, PcmAudioSpec>? {
        if (!hasWavMagic(wavBytes) || wavBytes.size < 44) return null
        val buf = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN)
        var offset = 12
        var sampleRate = 24_000
        var channels = 1
        var bitsPerSample = 16
        while (offset + 8 <= wavBytes.size) {
            val chunkId = String(wavBytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(offset + 4).coerceAtLeast(0)
            val bodyStart = offset + 8
            if (chunkId == "fmt " && bodyStart + 16 <= wavBytes.size) {
                channels = buf.getShort(bodyStart + 2).toInt().coerceIn(1, 2)
                sampleRate = buf.getInt(bodyStart + 4).coerceIn(8_000, 96_000)
                bitsPerSample = buf.getShort(bodyStart + 14).toInt().coerceIn(8, 32)
            } else if (chunkId == "data") {
                val end = (bodyStart + chunkSize).coerceAtMost(wavBytes.size)
                if (end > bodyStart) {
                    return wavBytes.copyOfRange(bodyStart, end) to PcmAudioSpec(sampleRate, channels, bitsPerSample)
                }
            }
            val next = bodyStart + chunkSize + (chunkSize and 1)
            if (next <= offset) break
            offset = next
        }
        return null
    }

    /** Downmixes stereo PCM16 to mono PCM16, or returns input if already mono. */
    fun ensureMonoPcm16(pcmBytes: ByteArray, channels: Int): ByteArray {
        if (channels <= 1) return pcmBytes
        val frameBytes = channels * 2
        val frames = pcmBytes.size / frameBytes
        if (frames <= 0) return ByteArray(0)
        val inBuf = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = ByteArray(frames * 2)
        val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            var sum = 0
            for (c in 0 until channels) {
                sum += inBuf.getShort((i * channels + c) * 2).toInt()
            }
            outBuf.putShort(i * 2, (sum / channels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
        }
        return out
    }

    /**
     * Linearly resamples mono 16-bit little-endian PCM from [srcRate] to [dstRate] (e.g., 24000 Hz -> 48000 Hz for Opus).
     */
    fun resamplePcm16Mono(pcmBytes: ByteArray, srcRate: Int, dstRate: Int): ByteArray {
        if (srcRate <= 0 || dstRate <= 0 || srcRate == dstRate) return pcmBytes
        val srcSamples = pcmBytes.size / 2
        if (srcSamples < 2) return pcmBytes
        val dstSamples = ((srcSamples.toLong() * dstRate.toLong()) / srcRate.toLong()).toInt().coerceAtLeast(1)
        val inBuf = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = ByteArray(dstSamples * 2)
        val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        val ratio = (srcSamples - 1).toDouble() / (dstSamples - 1).coerceAtLeast(1).toDouble()

        for (i in 0 until dstSamples) {
            val pos = i * ratio
            val idx0 = pos.toInt().coerceIn(0, srcSamples - 1)
            val idx1 = (idx0 + 1).coerceAtMost(srcSamples - 1)
            val frac = pos - idx0
            val s0 = inBuf.getShort(idx0 * 2).toDouble()
            val s1 = inBuf.getShort(idx1 * 2).toDouble()
            val interpolated = (s0 + (s1 - s0) * frac).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            outBuf.putShort(i * 2, interpolated.toShort())
        }
        return out
    }

    /**
     * Concatenates multiple mono PCM16 chunks with a natural brief silence pause between sentences.
     */
    fun concatenatePcm16Mono(
        chunks: List<ByteArray>,
        sampleRate: Int = 24_000,
        silenceGapMs: Int = 180
    ): ByteArray {
        if (chunks.isEmpty()) return ByteArray(0)
        if (chunks.size == 1) return chunks.first()
        val gapSamples = (sampleRate * silenceGapMs) / 1000
        val gapBytes = ByteArray(gapSamples * 2) // 0x00 silence
        val out = ByteArrayOutputStream()
        chunks.forEachIndexed { idx, chunk ->
            val alignedLen = chunk.size - (chunk.size % 2)
            if (alignedLen > 0) out.write(chunk, 0, alignedLen)
            if (idx < chunks.lastIndex && gapBytes.isNotEmpty()) {
                out.write(gapBytes)
            }
        }
        return out.toByteArray()
    }

    /**
     * Encodes 16-bit PCM bytes into a genuine OGG/Opus file using Android API 29+ MediaCodec + MediaMuxer(MUXER_OUTPUT_OGG).
     * Automatically resamples to 48000 Hz mono for universal Opus encoder & Bale player compatibility.
     * Returns true ONLY if the output file exists, is non-empty, and starts with valid `OggS` magic bytes.
     */
    fun encodePcm16ToOggOpus(
        pcmBytes: ByteArray,
        sampleRate: Int,
        channels: Int = 1,
        outputFile: File,
        bitrateBps: Int = 32_000
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        if (pcmBytes.size < 64) return false

        val targetRate = 48_000
        val monoPcm = ensureMonoPcm16(pcmBytes, channels)
        val resampledPcm = resamplePcm16Mono(monoPcm, sampleRate, targetRate)
        if (resampledPcm.size < 64) return false

        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        return try {
            outputFile.parentFile?.mkdirs()
            if (outputFile.exists()) outputFile.delete()

            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, targetRate, 1).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            }

            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG)
            var trackIndex = -1

            val bufferInfo = MediaCodec.BufferInfo()
            // 20ms frame at 48kHz mono 16-bit = 960 samples = 1920 bytes
            val frameChunkBytes = 1920
            var inputOffset = 0
            var inputDone = false
            var outputDone = false
            var totalInputSamples = 0L

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            val remaining = resampledPcm.size - inputOffset
                            if (remaining <= 0) {
                                val ptsUs = (totalInputSamples * 1_000_000L) / targetRate
                                codec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val toWrite = minOf(remaining, frameChunkBytes, inBuf.capacity())
                                val alignedWrite = toWrite - (toWrite % 2)
                                inBuf.put(resampledPcm, inputOffset, alignedWrite)
                                val ptsUs = (totalInputSamples * 1_000_000L) / targetRate
                                inputOffset += alignedWrite
                                totalInputSamples += (alignedWrite / 2)
                                val flags = if (inputOffset >= resampledPcm.size) {
                                    inputDone = true
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                } else {
                                    0
                                }
                                codec.queueInputBuffer(inIdx, 0, alignedWrite, ptsUs, flags)
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        val isCodecConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (outBuf != null && bufferInfo.size > 0 && !isCodecConfig && muxerStarted && trackIndex >= 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                        }
                        val eos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outIdx, false)
                        if (eos) outputDone = true
                    }
                }
            }

            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
            muxer = null
            runCatching { codec.stop() }
            runCatching { codec.release() }
            codec = null

            val valid = outputFile.exists() && outputFile.length() > 128L && hasOggMagic(outputFile.readBytes())
            if (!valid) outputFile.delete()
            valid
        } catch (e: Throwable) {
            if (BuildConfig.DEBUG) Log.w(TAG, "OGG/Opus encoding unavailable (${e.javaClass.simpleName}): ${e.message}")
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { outputFile.delete() }
            false
        }
    }

    /**
     * Decodes a compressed audio file (e.g. MP3/M4A) to mono PCM16 using Android MediaExtractor + MediaCodec,
     * then encodes to OGG/Opus on API 29+.
     */
    fun transcodeCompressedFileToOggOpus(inputFile: File, outputFile: File): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        if (!inputFile.exists() || inputFile.length() < 64L) return false

        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        return try {
            extractor.setDataSource(inputFile.absolutePath)
            var audioTrack = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    trackFormat = fmt
                    break
                }
            }
            if (audioTrack < 0 || trackFormat == null) return false
            extractor.selectTrack(audioTrack)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: return false
            var decodedRate = trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var decodedChannels = trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(trackFormat, null, null, 0)
            decoder.start()

            val pcmOut = ByteArrayOutputStream()
            val info = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false

            while (!sawOutputEos) {
                if (!sawInputEos) {
                    val inIdx = decoder.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sawInputEos = true
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }
                val outIdx = decoder.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = decoder.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            decodedRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            decodedChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            val chunk = ByteArray(info.size)
                            outBuf.position(info.offset)
                            outBuf.get(chunk)
                            pcmOut.write(chunk)
                        }
                        val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        decoder.releaseOutputBuffer(outIdx, false)
                        if (eos) sawOutputEos = true
                    }
                }
            }

            runCatching { decoder.stop() }
            runCatching { decoder.release() }
            decoder = null
            extractor.release()

            val decodedPcm = pcmOut.toByteArray()
            if (decodedPcm.size < 64) return false
            encodePcm16ToOggOpus(
                pcmBytes = decodedPcm,
                sampleRate = decodedRate,
                channels = decodedChannels,
                outputFile = outputFile
            )
        } catch (e: Throwable) {
            if (BuildConfig.DEBUG) Log.w(TAG, "Compressed audio decode->Opus failed: ${e.message}")
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
            runCatching { outputFile.delete() }
            false
        }
    }
}
