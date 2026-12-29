package com.localcaption.app.audio

import com.localcaption.app.R
import com.localcaption.app.localText

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Random access to the mono PCM WAV files produced by SessionWavRecorder. */
internal class RecordingPcmReader(file: File) : AutoCloseable {
    private val input = RandomAccessFile(file, "r")
    val size: Int

    init {
        try {
            val header = ByteArray(44)
            input.readFully(header)
            val pcm = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            require(String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(header, 8, 8, Charsets.US_ASCII) == "WAVEfmt " &&
                pcm.getInt(16) == 16 && pcm.getShort(20).toInt() == 1 &&
                pcm.getShort(22).toInt() == 1 && pcm.getInt(24) == AudioCaptureSource.SAMPLE_RATE &&
                pcm.getShort(34).toInt() == 16 && String(header, 36, 4, Charsets.US_ASCII) == "data") {
                localText(R.string.audio_unsupported_original_recording_format)
            }
            val bytes = Integer.toUnsignedLong(pcm.getInt(40))
            require(bytes in 2L..(input.length() - 44) && bytes % 2 == 0L) { localText(R.string.audio_incomplete_original_recording) }
            size = (bytes / 2).toInt()
        } catch (failure: Throwable) {
            input.close()
            throw failure
        }
    }

    fun read(start: Int, end: Int): FloatArray {
        require(start in 0..end && end <= size)
        val samples = FloatArray(end - start)
        val buffer = ByteArray(minOf(samples.size * 2L, 8192L).toInt())
        val pcm = ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN)
        input.seek(44L + start * 2L)
        var index = 0
        while (index < samples.size) {
            val count = minOf(samples.size - index, buffer.size / 2)
            input.readFully(buffer, 0, count * 2)
            pcm.rewind()
            repeat(count) { samples[index++] = pcm.short / 32768f }
        }
        return samples
    }

    override fun close() = input.close()
}
