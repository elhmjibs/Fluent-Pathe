package com.example.core.transcription

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

data class PreprocessedAudio(
    val pcmFile: File,
    val sampleCount: Long,
    val durationMs: Long,
    val sourceSampleRate: Int,
    val sourceChannels: Int,
    val sourceMime: String
)

sealed interface AudioPreprocessResult {
    data class Success(val audio: PreprocessedAudio) : AudioPreprocessResult
    data class Failure(val error: LocalTranscriptionError) : AudioPreprocessResult
}

/**
 * Streaming media-to-Whisper-PCM preprocessor.
 *
 * Decodes local audio and video files (`mp3`, `m4a`, `aac`, `wav`, `flac`, `ogg`, `opus`,
 * `mp4`, `mov`, `mkv`, `webm`) into a mono 16 kHz IEEE float32 little-endian temp file
 * without loading the entire waveform into RAM.
 *
 * Includes a pure-Kotlin streaming WAV decoder for uncompressed PCM (8/16/24/32-bit) and
 * IEEE float32 WAV files (also directly unit-testable on JVM without Android codecs).
 */
class AudioPreprocessor(private val context: Context) {

    companion object {
        const val TARGET_SAMPLE_RATE = 16000
        private const val MIN_AUDIO_SAMPLES = 1600L // 0.1s
        private const val MIN_FREE_TEMP_BYTES = 24L * 1024L * 1024L

        val SUPPORTED_AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "wav", "flac", "ogg", "opus")
        val SUPPORTED_VIDEO_EXTENSIONS = setOf("mp4", "mov", "mkv", "webm")
        val ALL_SUPPORTED_EXTENSIONS = SUPPORTED_AUDIO_EXTENSIONS + SUPPORTED_VIDEO_EXTENSIONS

        fun isSupportedMedia(fileName: String?, mimeType: String?): Boolean {
            val ext = fileName?.substringAfterLast('.', "")?.lowercase(Locale.US).orEmpty()
            val mime = mimeType?.lowercase(Locale.US).orEmpty()
            return ext in ALL_SUPPORTED_EXTENSIONS ||
                mime.startsWith("audio/") ||
                mime.startsWith("video/")
        }

        /**
         * Streaming linear resampler from arbitrary sampleRate -> 16 kHz mono float32.
         * Keeps only 1 previous sample across chunk boundaries so memory stays O(chunk).
         */
        class StreamingResampler(private val inputSampleRate: Int, private val outputSampleRate: Int = TARGET_SAMPLE_RATE) {
            private val ratio: Double = inputSampleRate.toDouble() / outputSampleRate.toDouble()
            private var position = 0.0
            private var prevSample = 0f
            private var hasPrev = false

            fun process(input: FloatArray, inputCount: Int, emit: (Float) -> Unit) {
                if (inputCount <= 0) return
                if (inputSampleRate == outputSampleRate) {
                    for (i in 0 until inputCount) {
                        emit(sanitize(input[i]))
                    }
                    return
                }
                if (!hasPrev) {
                    prevSample = input[0]
                    position = 1.0 // Virtual array: v[0] = prevSample, v[1..inputCount] = input[0..inputCount-1]
                    hasPrev = true
                }
                while (position < inputCount.toDouble()) {
                    val idx = position.toInt() // 0 <= idx < inputCount
                    val frac = (position - idx.toDouble()).toFloat()
                    val s0 = if (idx == 0) prevSample else input[idx - 1]
                    val s1 = input[idx]
                    val out = s0 + (s1 - s0) * frac
                    emit(sanitize(out))
                    position += ratio
                }
                position -= inputCount.toDouble()
                prevSample = input[inputCount - 1]
            }

            private fun sanitize(v: Float): Float {
                return if (!v.isFinite()) 0f else v.coerceIn(-1.0f, 1.0f)
            }
        }

        /**
         * Pure-Kotlin streaming decoder for RIFF/WAVE files (PCM 8/16/24/32-bit and IEEE float32).
         * Converts multi-channel audio to mono and resamples to 16 kHz directly to [outputFile].
         */
        fun decodeWavStreamToF32(
            inputStream: InputStream,
            outputFile: File,
            shouldCancel: () -> Boolean = { false },
            onProgress: ((percent: Int) -> Unit)? = null
        ): AudioPreprocessResult {
            val buffered = BufferedInputStream(inputStream, 64 * 1024)
            val dataIn = DataInputStream(buffered)
            var out: BufferedOutputStream? = null

            try {
                val riff = ByteArray(4)
                if (readFully(dataIn, riff) < 4 || String(riff, Charsets.US_ASCII) != "RIFF") {
                    return AudioPreprocessResult.Failure(
                        LocalTranscriptionError(LocalTranscriptionErrorCode.MEDIA_DECODE_FAILED, "Not a valid WAV file (missing RIFF header).")
                    )
                }
                readIntLE(dataIn) // chunk size
                val wave = ByteArray(4)
                if (readFully(dataIn, wave) < 4 || String(wave, Charsets.US_ASCII) != "WAVE") {
                    return AudioPreprocessResult.Failure(
                        LocalTranscriptionError(LocalTranscriptionErrorCode.MEDIA_DECODE_FAILED, "Not a valid WAV file (missing WAVE marker).")
                    )
                }

                var audioFormat = 0
                var channels = 0
                var sampleRate = 0
                var bitsPerSample = 0
                var dataSize = -1L
                var foundFmt = false
                var foundData = false

                val chunkIdBuf = ByteArray(4)
                while (readFully(dataIn, chunkIdBuf) == 4) {
                    val chunkId = String(chunkIdBuf, Charsets.US_ASCII)
                    val chunkSize = readUInt32LE(dataIn)
                    if (chunkSize < 0L || chunkSize > 4_294_967_295L) {
                        return AudioPreprocessResult.Failure(
                            LocalTranscriptionError(LocalTranscriptionErrorCode.MEDIA_DECODE_FAILED, "Corrupted WAV chunk length.")
                        )
                    }

                    if (chunkId == "fmt ") {
                        if (chunkSize < 16L) {
                            return AudioPreprocessResult.Failure(
                                LocalTranscriptionError(LocalTranscriptionErrorCode.MEDIA_DECODE_FAILED, "Invalid WAV fmt chunk.")
                            )
                        }
                        audioFormat = readUInt16LE(dataIn)
                        channels = readUInt16LE(dataIn)
                        sampleRate = readUInt32LE(dataIn).toInt()
                        readUInt32LE(dataIn) // byteRate
                        readUInt16LE(dataIn) // blockAlign
                        bitsPerSample = readUInt16LE(dataIn)
                        val remainingFmt = chunkSize - 16L
                        if (remainingFmt > 0L) skipFully(dataIn, remainingFmt)
                        foundFmt = true
                    } else if (chunkId == "data") {
                        dataSize = chunkSize
                        foundData = true
                        break
                    } else {
                        skipFully(dataIn, chunkSize)
                    }
                    // RIFF chunks are word-aligned (pad byte when odd size)
                    if (chunkSize % 2L == 1L) {
                        skipFully(dataIn, 1L)
                    }
                }

                if (!foundFmt || !foundData) {
                    return AudioPreprocessResult.Failure(
                        LocalTranscriptionError(LocalTranscriptionErrorCode.MISSING_AUDIO_TRACK, "WAV file contains no audio data chunk.")
                    )
                }
                if (channels <= 0 || channels > 16 || sampleRate <= 0 || sampleRate > 384_000) {
                    return AudioPreprocessResult.Failure(
                        LocalTranscriptionError(LocalTranscriptionErrorCode.UNSUPPORTED_MEDIA, "Unsupported WAV channel count ($channels) or sample rate ($sampleRate Hz).")
                    )
                }
                // audioFormat: 1 = PCM integer, 3 = IEEE float, 65534 = WAVE_FORMAT_EXTENSIBLE
                val supportedFormat = (audioFormat == 1 && bitsPerSample in setOf(8, 16, 24, 32)) ||
                    (audioFormat == 3 && bitsPerSample == 32) ||
                    (audioFormat == 65534 && bitsPerSample in setOf(16, 24, 32))
                if (!supportedFormat) {
                    return AudioPreprocessResult.Failure(
                        LocalTranscriptionError(LocalTranscriptionErrorCode.UNSUPPORTED_MEDIA, "Unsupported WAV encoding (format=$audioFormat, bits=$bitsPerSample).")
                    )
                }

                val bytesPerSample = bitsPerSample / 8
                val frameSize = bytesPerSample * channels
                val totalFrames = if (dataSize > 0L) dataSize / frameSize else 0L

                val outStream = BufferedOutputStream(FileOutputStream(outputFile), 64 * 1024)
                out = outStream

                val frameChunkCount = 4096
                val rawBuf = ByteArray(frameChunkCount * frameSize)
                val monoBuf = FloatArray(frameChunkCount)
                val outByteBuf = ByteBuffer.allocate(frameChunkCount * 4).order(ByteOrder.LITTLE_ENDIAN)
                val resampler = StreamingResampler(sampleRate, TARGET_SAMPLE_RATE)

                var bytesRemaining = dataSize
                var framesReadTotal = 0L
                var outputSamples = 0L
                var lastPct = -1

                fun flushFloat(sample: Float) {
                    if (outByteBuf.remaining() < 4) {
                        outStream.write(outByteBuf.array(), 0, outByteBuf.position())
                        outByteBuf.clear()
                    }
                    outByteBuf.putFloat(sample)
                    outputSamples++
                }

                while (bytesRemaining > 0L) {
                    if (shouldCancel()) {
                        outStream.close()
                        out = null
                        outputFile.delete()
                        return AudioPreprocessResult.Failure(
                            LocalTranscriptionError(LocalTranscriptionErrorCode.CANCELLED, "Audio extraction cancelled.")
                        )
                    }
                    val toRead = minOf(rawBuf.size.toLong(), bytesRemaining).toInt()
                    val alignedToRead = (toRead / frameSize) * frameSize
                    if (alignedToRead <= 0) break

                    val read = dataIn.read(rawBuf, 0, alignedToRead)
                    if (read <= 0) break
                    val framesRead = read / frameSize
                    if (framesRead <= 0) break
                    bytesRemaining -= (framesRead * frameSize).toLong()

                    for (f in 0 until framesRead) {
                        var sum = 0f
                        val frameOffset = f * frameSize
                        for (ch in 0 until channels) {
                            val off = frameOffset + ch * bytesPerSample
                            val s = when {
                                audioFormat == 3 && bitsPerSample == 32 -> {
                                    val bits = (rawBuf[off].toInt() and 0xFF) or
                                        ((rawBuf[off + 1].toInt() and 0xFF) shl 8) or
                                        ((rawBuf[off + 2].toInt() and 0xFF) shl 16) or
                                        ((rawBuf[off + 3].toInt() and 0xFF) shl 24)
                                    Float.fromBits(bits)
                                }
                                bitsPerSample == 8 -> ((rawBuf[off].toInt() and 0xFF) - 128) / 128f
                                bitsPerSample == 16 -> {
                                    val lo = rawBuf[off].toInt() and 0xFF
                                    val hi = rawBuf[off + 1].toInt()
                                    ((hi shl 8) or lo) / 32768f
                                }
                                bitsPerSample == 24 -> {
                                    val b0 = rawBuf[off].toInt() and 0xFF
                                    val b1 = rawBuf[off + 1].toInt() and 0xFF
                                    val b2 = rawBuf[off + 2].toInt()
                                    ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
                                }
                                else -> { // 32-bit signed int PCM
                                    val v = (rawBuf[off].toInt() and 0xFF) or
                                        ((rawBuf[off + 1].toInt() and 0xFF) shl 8) or
                                        ((rawBuf[off + 2].toInt() and 0xFF) shl 16) or
                                        (rawBuf[off + 3].toInt() shl 24)
                                    v / 2147483648f
                                }
                            }
                            sum += if (s.isFinite()) s else 0f
                        }
                        monoBuf[f] = (sum / channels.toFloat()).coerceIn(-1f, 1f)
                    }

                    resampler.process(monoBuf, framesRead, ::flushFloat)
                    framesReadTotal += framesRead

                    if (totalFrames > 0L && onProgress != null) {
                        val pct = ((framesReadTotal * 100L) / totalFrames).toInt().coerceIn(0, 100)
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(pct)
                        }
                    }
                }

                if (outByteBuf.position() > 0) {
                    outStream.write(outByteBuf.array(), 0, outByteBuf.position())
                    outByteBuf.clear()
                }
                outStream.flush()
                outStream.close()
                out = null

                if (outputSamples < MIN_AUDIO_SAMPLES) {
                    outputFile.delete()
                    return AudioPreprocessResult.Failure(
                        LocalTranscriptionError(LocalTranscriptionErrorCode.EMPTY_AUDIO, "Audio file is too short or contains no readable samples.")
                    )
                }

                val durationMs = (outputSamples * 1000L) / TARGET_SAMPLE_RATE
                return AudioPreprocessResult.Success(
                    PreprocessedAudio(
                        pcmFile = outputFile,
                        sampleCount = outputSamples,
                        durationMs = durationMs,
                        sourceSampleRate = sampleRate,
                        sourceChannels = channels,
                        sourceMime = "audio/wav"
                    )
                )
            } catch (io: IOException) {
                outputFile.delete()
                return AudioPreprocessResult.Failure(
                    LocalTranscriptionError(
                        LocalTranscriptionErrorCode.MEDIA_DECODE_FAILED,
                        "Failed to read WAV file: ${io.message ?: "I/O error"}"
                    )
                )
            } finally {
                runCatching { out?.close() }
            }
        }

        private fun readFully(input: InputStream, buf: ByteArray): Int {
            var total = 0
            while (total < buf.size) {
                val r = input.read(buf, total, buf.size - total)
                if (r <= 0) break
                total += r
            }
            return total
        }

        private fun skipFully(input: InputStream, bytes: Long) {
            var remaining = bytes
            val discard = ByteArray(4096)
            while (remaining > 0L) {
                val skipped = input.skip(remaining)
                if (skipped > 0L) {
                    remaining -= skipped
                } else {
                    val toRead = minOf(discard.size.toLong(), remaining).toInt()
                    val r = input.read(discard, 0, toRead)
                    if (r <= 0) break
                    remaining -= r
                }
            }
        }

        private fun readIntLE(input: InputStream): Int {
            val b = ByteArray(4)
            if (readFully(input, b) < 4) return 0
            return (b[0].toInt() and 0xFF) or
                ((b[1].toInt() and 0xFF) shl 8) or
                ((b[2].toInt() and 0xFF) shl 16) or
                ((b[3].toInt() and 0xFF) shl 24)
        }

        private fun readUInt32LE(input: InputStream): Long {
            return readIntLE(input).toLong() and 0xFFFFFFFFL
        }

        private fun readUInt16LE(input: InputStream): Int {
            val b = ByteArray(2)
            if (readFully(input, b) < 2) return 0
            return (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8)
        }
    }

    /**
     * Extracts & normalizes audio from a SAF content [uri] or file path into a mono 16 kHz float32
     * temp file inside [outputDir]. Caller is responsible for deleting [PreprocessedAudio.pcmFile].
     */
    suspend fun preprocess(
        uri: Uri,
        outputDir: File = File(context.cacheDir, "whisper_tmp"),
        onProgress: (percent: Int) -> Unit = {}
    ): AudioPreprocessResult = withContext(Dispatchers.IO) {
        if (!outputDir.exists() && !outputDir.mkdirs()) {
            return@withContext AudioPreprocessResult.Failure(
                LocalTranscriptionError(LocalTranscriptionErrorCode.STORAGE_ERROR, "Could not create temporary audio directory.")
            )
        }
        if (outputDir.usableSpace in 1 until MIN_FREE_TEMP_BYTES) {
            return@withContext AudioPreprocessResult.Failure(
                LocalTranscriptionError(
                    LocalTranscriptionErrorCode.INSUFFICIENT_STORAGE,
                    "Low device storage. Free at least 24 MB before transcribing."
                )
            )
        }

        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty().lowercase(Locale.US)
        val pathHint = uri.lastPathSegment.orEmpty().lowercase(Locale.US)
        val tempFile = File(outputDir, "fp_pcm_${System.nanoTime()}.f32")

        // Prefer our fast pure-Kotlin streaming WAV decoder for .wav inputs (avoids MediaCodec quirks)
        if (mime == "audio/wav" || mime == "audio/x-wav" || pathHint.endsWith(".wav")) {
            val stream = runCatching {
                if (uri.scheme == "file") FileInputStream(File(uri.path ?: ""))
                else context.contentResolver.openInputStream(uri)
            }.getOrNull()
            if (stream != null) {
                val wavResult = stream.use { input ->
                    decodeWavStreamToF32(
                        inputStream = input,
                        outputFile = tempFile,
                        shouldCancel = { false },
                        onProgress = onProgress
                    )
                }
                if (wavResult is AudioPreprocessResult.Success) {
                    return@withContext wavResult
                }
                // Fall back to MediaExtractor/MediaCodec if it's a compressed WAV variant (e.g., ADPCM).
                tempFile.delete()
            }
        }

        decodeWithMediaCodec(uri, tempFile, onProgress)
    }

    private suspend fun decodeWithMediaCodec(
        uri: Uri,
        outputFile: File,
        onProgress: (percent: Int) -> Unit
    ): AudioPreprocessResult = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var outStream: BufferedOutputStream? = null

        try {
            if (uri.scheme == "file") {
                val path = uri.path ?: throw IOException("Invalid file path.")
                extractor.setDataSource(path)
            } else {
                extractor.setDataSource(context, uri, null)
            }

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            var mime = ""
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val trackMime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (trackMime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = format
                    mime = trackMime
                    break
                }
            }

            if (audioTrackIndex < 0 || inputFormat == null) {
                return@withContext AudioPreprocessResult.Failure(
                    LocalTranscriptionError(
                        LocalTranscriptionErrorCode.MISSING_AUDIO_TRACK,
                        "This file does not contain an audio track to transcribe."
                    )
                )
            }

            extractor.selectTrack(audioTrackIndex)
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else 0L

            var sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else TARGET_SAMPLE_RATE
            var channels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 1
            var pcmEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                inputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
            ) {
                inputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            val stream = BufferedOutputStream(FileOutputStream(outputFile), 64 * 1024)
            outStream = stream

            var resampler = StreamingResampler(sampleRate, TARGET_SAMPLE_RATE)
            var monoScratch = FloatArray(4096)
            val outByteBuf = ByteBuffer.allocate(8192 * 4).order(ByteOrder.LITTLE_ENDIAN)
            var outputSamples = 0L
            var lastPct = -1

            fun emitFloat(sample: Float) {
                if (outByteBuf.remaining() < 4) {
                    stream.write(outByteBuf.array(), 0, outByteBuf.position())
                    outByteBuf.clear()
                }
                outByteBuf.putFloat(sample)
                outputSamples++
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                currentCoroutineContext().ensureActive()

                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIdx, 0, 0, 0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(
                                    inIdx, 0, sampleSize, extractor.sampleTime, 0
                                )
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val fmt = codec.outputFormat
                        val newRate = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        } else sampleRate
                        channels = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        } else channels
                        pcmEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else {
                            AudioFormat.ENCODING_PCM_16BIT
                        }
                        if (newRate != sampleRate && newRate > 0) {
                            sampleRate = newRate
                            resampler = StreamingResampler(sampleRate, TARGET_SAMPLE_RATE)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)

                            val frames = when (pcmEncoding) {
                                AudioFormat.ENCODING_PCM_FLOAT -> {
                                    val totalFloats = bufferInfo.size / 4
                                    totalFloats / channels
                                }
                                AudioFormat.ENCODING_PCM_8BIT -> bufferInfo.size / channels
                                else -> {
                                    val totalShorts = bufferInfo.size / 2
                                    totalShorts / channels
                                }
                            }

                            if (frames > monoScratch.size) {
                                monoScratch = FloatArray(frames)
                            }

                            for (f in 0 until frames) {
                                var sum = 0f
                                for (ch in 0 until channels) {
                                    val s = when (pcmEncoding) {
                                        AudioFormat.ENCODING_PCM_FLOAT -> outBuf.float
                                        AudioFormat.ENCODING_PCM_8BIT -> ((outBuf.get().toInt() and 0xFF) - 128) / 128f
                                        else -> outBuf.short / 32768f
                                    }
                                    sum += if (s.isFinite()) s else 0f
                                }
                                monoScratch[f] = (sum / channels.toFloat()).coerceIn(-1f, 1f)
                            }

                            resampler.process(monoScratch, frames, ::emitFloat)

                            if (durationUs > 0L) {
                                val pct = ((bufferInfo.presentationTimeUs * 100L) / durationUs).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }

                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            if (outByteBuf.position() > 0) {
                stream.write(outByteBuf.array(), 0, outByteBuf.position())
                outByteBuf.clear()
            }
            stream.flush()
            stream.close()
            outStream = null

            if (outputSamples < MIN_AUDIO_SAMPLES) {
                outputFile.delete()
                return@withContext AudioPreprocessResult.Failure(
                    LocalTranscriptionError(
                        LocalTranscriptionErrorCode.EMPTY_AUDIO,
                        "Decoded audio is empty or too short (minimum 0.1 seconds)."
                    )
                )
            }

            val durationMs = (outputSamples * 1000L) / TARGET_SAMPLE_RATE
            onProgress(100)
            AudioPreprocessResult.Success(
                PreprocessedAudio(
                    pcmFile = outputFile,
                    sampleCount = outputSamples,
                    durationMs = durationMs,
                    sourceSampleRate = sampleRate,
                    sourceChannels = channels,
                    sourceMime = mime
                )
            )
        } catch (ce: CancellationException) {
            outputFile.delete()
            throw ce
        } catch (se: SecurityException) {
            outputFile.delete()
            AudioPreprocessResult.Failure(
                LocalTranscriptionError(
                    LocalTranscriptionErrorCode.MEDIA_DECODE_FAILED,
                    "Permission to read this media file expired. Please re-import the file."
                )
            )
        } catch (e: IOException) {
            outputFile.delete()
            val noSpace = e.message.orEmpty().contains("ENOSPC", ignoreCase = true) ||
                e.message.orEmpty().contains("No space left", ignoreCase = true)
            AudioPreprocessResult.Failure(
                LocalTranscriptionError(
                    if (noSpace) LocalTranscriptionErrorCode.INSUFFICIENT_STORAGE else LocalTranscriptionErrorCode.MEDIA_DECODE_FAILED,
                    if (noSpace) "Ran out of storage while extracting audio." else "Failed to read media file: ${e.message ?: "I/O error"}"
                )
            )
        } catch (e: Exception) {
            outputFile.delete()
            AudioPreprocessResult.Failure(
                LocalTranscriptionError(
                    LocalTranscriptionErrorCode.UNSUPPORTED_MEDIA,
                    "Could not decode this audio/video format (${e.message ?: e.javaClass.simpleName}). Try MP3, M4A, WAV, or MP4."
                )
            )
        } finally {
            runCatching { outStream?.close() }
            runCatching {
                codec?.stop()
                codec?.release()
            }
            runCatching { extractor.release() }
        }
    }

    fun cleanupTempFiles(maxAgeMs: Long = 6L * 60L * 60L * 1000L) {
        val dir = File(context.cacheDir, "whisper_tmp")
        if (!dir.exists()) return
        val cutoff = System.currentTimeMillis() - maxAgeMs
        dir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) {
                runCatching { file.delete() }
            }
        }
    }
}
