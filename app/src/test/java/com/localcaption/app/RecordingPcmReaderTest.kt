package com.localcaption.app

import com.localcaption.app.audio.RecordingPcmReader
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecordingPcmReaderTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun readsOnlyRequestedSamplesNearEndOfLongRecording() {
        val file = folder.newFile("long.wav")
        val sampleCount = 52 * 60 * 16_000
        val dataBytes = sampleCount * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataBytes)
            put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(16_000)
            putInt(32_000)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes)
        }
        RandomAccessFile(file, "rw").use { output ->
            output.write(header.array())
            output.seek(44L + dataBytes - 6)
            output.write(byteArrayOf(0, -128, 0, 0, 0, 64))
        }
        RecordingPcmReader(file).use { audio ->
            assertEquals(sampleCount, audio.size)
            assertArrayEquals(floatArrayOf(-1f, 0f, 0.5f), audio.read(sampleCount - 3, sampleCount), 0f)
        }
    }
}
