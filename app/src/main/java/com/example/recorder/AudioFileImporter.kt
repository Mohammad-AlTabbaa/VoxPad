package com.example.recorder

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.example.asr.AudioPreprocessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.sqrt

data class ImportedAudioResult(
    val title: String,
    val wavFile: File,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val waveformPeaks: List<Float>
)

/**
 * Decodes Android-supported audio formats (MP3, M4A, AAC, WAV, OGG, FLAC, OPUS) completely
 * offline using MediaExtractor + MediaCodec and converts them to 16 kHz mono PCM16 WAV.
 */
object AudioFileImporter {

    suspend fun importToWav(
        context: Context,
        sourceUri: Uri,
        targetWavFile: File,
        onProgress: (Float) -> Unit
    ): Result<ImportedAudioResult> = withContext(Dispatchers.IO) {
        val writer = WavStreamWriter(targetWavFile)
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null

        runCatching {
            val title = queryDisplayName(context, sourceUri)
                .substringBeforeLast('.')
                .ifBlank { "Imported Audio" }

            extractor = MediaExtractor()
            val fd = context.contentResolver.openAssetFileDescriptor(sourceUri, "r")
                ?: throw IllegalStateException("Cannot open the selected audio file.")
            fd.use { afd ->
                if (afd.declaredLength < 0) {
                    extractor!!.setDataSource(afd.fileDescriptor)
                } else {
                    extractor!!.setDataSource(afd.fileDescriptor, afd.startOffset, afd.declaredLength)
                }
            }

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor!!.trackCount) {
                val fmt = extractor!!.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) {
                throw IllegalStateException("The selected file does not contain an audio track.")
            }

            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("Unknown audio format.")
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1L)
            } else {
                0L
            }

            extractor!!.selectTrack(audioTrackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            codec!!.configure(inputFormat, null, null, 0)
            codec!!.start()

            writer.open()
            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var channels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else 1
            var sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)
            } else 44_100
            var pcmEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                inputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
            ) {
                inputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }

            // Linear resampler state
            var resamplePhase = 0.0
            val peakBuckets = ArrayList<Float>(128)
            var windowSumSq = 0.0
            var windowCount = 0
            val outChunk = ShortArray(2048)
            var outLen = 0

            while (!outputDone && coroutineContext.isActive) {
                if (!inputDone) {
                    val inIdx = codec!!.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec!!.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val read = extractor!!.readSampleData(inBuf, 0)
                            if (read < 0) {
                                codec!!.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                val pts = extractor!!.sampleTime.coerceAtLeast(0L)
                                codec!!.queueInputBuffer(inIdx, 0, read, pts, 0)
                                extractor!!.advance()
                                if (durationUs > 0L) {
                                    onProgress((pts.toFloat() / durationUs.toFloat()).coerceIn(0f, 0.99f))
                                }
                            }
                        }
                    }
                }

                val outIdx = codec!!.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec!!.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec!!.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)

                            val rawMono = decodeToMonoFloats(outBuf, bufferInfo.size, channels, pcmEncoding)
                            val mono = AudioPreprocessor.applyAntiAliasLowPass(
                                rawMono,
                                sourceRate = sampleRate,
                                targetRate = WavStreamWriter.SAMPLE_RATE
                            )
                            if (mono.isNotEmpty()) {
                                val step = sampleRate.toDouble() / WavStreamWriter.SAMPLE_RATE.toDouble()
                                var pos = resamplePhase
                                while (pos < mono.size) {
                                    val i0 = pos.toInt().coerceIn(0, mono.lastIndex)
                                    val i1 = (i0 + 1).coerceIn(0, mono.lastIndex)
                                    val frac = (pos - i0).toFloat()
                                    val v = mono[i0] * (1f - frac) + mono[i1] * frac
                                    val clamped = v.coerceIn(-1f, 1f)
                                    outChunk[outLen++] = (clamped * 32767f).toInt().toShort()
                                    windowSumSq += clamped * clamped
                                    windowCount++
                                    if (windowCount >= 1600) { // 100ms peak bucket
                                        val rms = sqrt(windowSumSq / windowCount).toFloat()
                                        peakBuckets.add((rms * 4.5f).coerceIn(0.05f, 1f))
                                        windowSumSq = 0.0
                                        windowCount = 0
                                    }
                                    if (outLen == outChunk.size) {
                                        writer.writePcm16(outChunk, outLen)
                                        outLen = 0
                                    }
                                    pos += step
                                }
                                resamplePhase = pos - mono.size
                            }
                        }
                        codec!!.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            if (!coroutineContext.isActive) {
                writer.abortAndDelete()
                throw IllegalStateException("Import cancelled.")
            }

            if (outLen > 0) {
                writer.writePcm16(outChunk, outLen)
            }
            if (windowCount > 0) {
                val rms = sqrt(windowSumSq / windowCount).toFloat()
                peakBuckets.add((rms * 4.5f).coerceIn(0.05f, 1f))
            }

            val (durationMs, fileSizeBytes) = writer.finalizeHeader()
            if (durationMs <= 0L) {
                writer.abortAndDelete()
                throw IllegalStateException("No decodable audio samples found in file.")
            }

            onProgress(1f)
            ImportedAudioResult(
                title = title,
                wavFile = targetWavFile,
                durationMs = durationMs,
                fileSizeBytes = fileSizeBytes,
                waveformPeaks = AudioRecordingsCodec.downsamplePeaks(peakBuckets)
            )
        }.onFailure {
            writer.abortAndDelete()
        }.also {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor?.release() }
        }
    }

    private fun decodeToMonoFloats(
        buf: java.nio.ByteBuffer,
        sizeBytes: Int,
        channels: Int,
        pcmEncoding: Int
    ): FloatArray {
        return if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val totalFloats = sizeBytes / 4
            val frameCount = totalFloats / channels
            if (frameCount <= 0) return FloatArray(0)
            val fb = buf.asFloatBuffer()
            FloatArray(frameCount) { f ->
                var sum = 0f
                for (ch in 0 until channels) {
                    sum += fb.get(f * channels + ch)
                }
                sum / channels
            }
        } else {
            val totalShorts = sizeBytes / 2
            val frameCount = totalShorts / channels
            if (frameCount <= 0) return FloatArray(0)
            val sb = buf.asShortBuffer()
            FloatArray(frameCount) { f ->
                var sum = 0f
                for (ch in 0 until channels) {
                    sum += sb.get(f * channels + ch) / 32768f
                }
                (sum / channels).let { if (abs(it) < 0.00001f) 0f else it }
            }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull().orEmpty().ifBlank { "Imported Audio" }
    }
}
