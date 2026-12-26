package com.example.recorder

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Incremental 16 kHz mono PCM16 WAV writer that writes a placeholder 44-byte RIFF header
 * and patches exact byte sizes on finalize so pause/resume and crash recovery stay simple.
 */
class WavStreamWriter(private val targetFile: File) {
    private var output: BufferedOutputStream? = null
    private var byteBuffer = ByteArray(4096)
    @Volatile
    var totalSamplesWritten: Long = 0L
        private set

    val dataBytesWritten: Long
        get() = totalSamplesWritten * 2L

    val durationMs: Long
        get() = (totalSamplesWritten * 1000L) / SAMPLE_RATE

    @Synchronized
    fun open() {
        targetFile.parentFile?.mkdirs()
        val fos = FileOutputStream(targetFile)
        val bos = BufferedOutputStream(fos, 16 * 1024)
        bos.write(buildHeader(0L))
        output = bos
        totalSamplesWritten = 0L
    }

    @Synchronized
    fun writePcm16(samples: ShortArray, count: Int) {
        val out = output ?: return
        if (count <= 0) return
        val bytesNeeded = count * 2
        if (byteBuffer.size < bytesNeeded) {
            byteBuffer = ByteArray(bytesNeeded)
        }
        var offset = 0
        for (i in 0 until count) {
            val s = samples[i].toInt()
            byteBuffer[offset++] = (s and 0xFF).toByte()
            byteBuffer[offset++] = ((s shr 8) and 0xFF).toByte()
        }
        out.write(byteBuffer, 0, bytesNeeded)
        totalSamplesWritten += count.toLong()
    }

    @Synchronized
    fun flush() {
        runCatching { output?.flush() }
    }

    @Synchronized
    fun finalizeHeader(): Pair<Long, Long> {
        val out = output
        output = null
        if (out != null) {
            runCatching { out.flush() }
            runCatching { out.close() }
        }
        val dataBytes = dataBytesWritten
        runCatching {
            RandomAccessFile(targetFile, "rw").use { raf ->
                raf.seek(0L)
                raf.write(buildHeader(dataBytes))
            }
        }
        return durationMs to targetFile.length()
    }

    @Synchronized
    fun abortAndDelete() {
        val out = output
        output = null
        runCatching { out?.close() }
        runCatching { targetFile.delete() }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val CHANNELS = 1
        const val BITS_PER_SAMPLE = 16
        const val HEADER_SIZE = 44

        fun buildHeader(dataBytes: Long): ByteArray {
            val totalDataLen = dataBytes + 36L
            val byteRate = (SAMPLE_RATE * CHANNELS * BITS_PER_SAMPLE / 8).toLong()
            val bb = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
            bb.put('R'.code.toByte())
            bb.put('I'.code.toByte())
            bb.put('F'.code.toByte())
            bb.put('F'.code.toByte())
            bb.putInt(totalDataLen.toInt())
            bb.put('W'.code.toByte())
            bb.put('A'.code.toByte())
            bb.put('V'.code.toByte())
            bb.put('E'.code.toByte())
            bb.put('f'.code.toByte())
            bb.put('m'.code.toByte())
            bb.put('t'.code.toByte())
            bb.put(' '.code.toByte())
            bb.putInt(16) // PCM subchunk size
            bb.putShort(1) // AudioFormat = PCM
            bb.putShort(CHANNELS.toShort())
            bb.putInt(SAMPLE_RATE)
            bb.putInt(byteRate.toInt())
            bb.putShort((CHANNELS * BITS_PER_SAMPLE / 8).toShort())
            bb.putShort(BITS_PER_SAMPLE.toShort())
            bb.put('d'.code.toByte())
            bb.put('a'.code.toByte())
            bb.put('t'.code.toByte())
            bb.put('a'.code.toByte())
            bb.putInt(dataBytes.toInt())
            return bb.array()
        }

        /**
         * Streams PCM16 frames from an existing 16 kHz mono WAV file for offline re-transcription.
         */
        suspend fun readPcm16Chunks(
            wavFile: File,
            chunkSamples: Int = 3200, // 200ms @ 16kHz
            onChunk: suspend (samples: ShortArray, count: Int, progress: Float) -> Boolean
        ) {
            val totalDataBytes = (wavFile.length() - HEADER_SIZE).coerceAtLeast(1L)
            val byteChunk = ByteArray(chunkSamples * 2)
            val shortChunk = ShortArray(chunkSamples)
            var bytesReadTotal = 0L

            FileInputStream(wavFile).use { fis ->
                var skipped = 0L
                while (skipped < HEADER_SIZE) {
                    val s = fis.skip(HEADER_SIZE - skipped)
                    if (s <= 0L) break
                    skipped += s
                }
                while (true) {
                    val n = fis.read(byteChunk)
                    if (n <= 0) break
                    val sampleCount = n / 2
                    for (i in 0 until sampleCount) {
                        val lo = byteChunk[i * 2].toInt() and 0xFF
                        val hi = byteChunk[i * 2 + 1].toInt()
                        shortChunk[i] = ((hi shl 8) or lo).toShort()
                    }
                    bytesReadTotal += n.toLong()
                    val progress = (bytesReadTotal.toFloat() / totalDataBytes.toFloat()).coerceIn(0f, 1f)
                    val shouldContinue = onChunk(shortChunk, sampleCount, progress)
                    if (!shouldContinue) break
                }
            }
        }
    }
}
