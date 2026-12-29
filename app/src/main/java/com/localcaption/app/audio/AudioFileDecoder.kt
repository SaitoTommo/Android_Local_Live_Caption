package com.localcaption.app.audio

import com.localcaption.app.R
import com.localcaption.app.localText

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteBuffer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.flow

private fun MediaFormat.converter(): PcmConverter {
    val encoding = getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
    require(encoding == AudioFormat.ENCODING_PCM_16BIT || encoding == AudioFormat.ENCODING_PCM_FLOAT) {
        localText(R.string.audio_use_a_16_bit_pcm_wav_or)
    }
    return PcmConverter(
        getInteger(MediaFormat.KEY_SAMPLE_RATE), getInteger(MediaFormat.KEY_CHANNEL_COUNT),
        encoding == AudioFormat.ENCODING_PCM_FLOAT,
    )
}

internal fun decodeRecording(context: Context, uri: Uri, progress: (Int) -> Unit) = flow {
    val extractor = MediaExtractor()
    try {
        require(uri.scheme == "content") { localText(R.string.audio_select_a_local_recording) }
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use {
            extractor.setDataSource(it)
        } ?: error(localText(R.string.audio_cannot_read_recording))
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: error(localText(R.string.audio_no_supported_audio_track_found))
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val duration = format.getLong(MediaFormat.KEY_DURATION, 0L)
        val mime = checkNotNull(format.getString(MediaFormat.KEY_MIME))
        var previous = -1
        fun report(time: Long) {
            if (duration <= 0 || time < 0) return
            val percent = (time * 100 / duration).coerceIn(0, 99).toInt()
            if (percent > previous) {
                progress(percent)
                previous = percent
            }
        }

        if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
            val converter = format.converter()
            var buffer = ByteBuffer.allocateDirect(65536)
            while (extractor.sampleTime >= 0) {
                currentCoroutineContext().ensureActive()
                val size = extractor.sampleSize
                require(size in 1..(8L * 1024 * 1024)) { localText(R.string.audio_invalid_audio_data_block) }
                if (size > buffer.capacity()) buffer = ByteBuffer.allocateDirect(size.toInt())
                buffer.clear()
                val count = extractor.readSampleData(buffer, 0)
                if (count < 0) break
                buffer.position(0)
                buffer.limit(count)
                report(extractor.sampleTime)
                emit(converter.convert(buffer))
                if (!extractor.advance()) break
            }
            return@flow
        }

        val codec = MediaCodec.createDecoderByType(mime)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputEnded = false
            var converter: PcmConverter? = null
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!inputEnded) {
                    val index = codec.dequeueInputBuffer(5000)
                    if (index >= 0) {
                        val input = checkNotNull(codec.getInputBuffer(index))
                        val size = extractor.readSampleData(input, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEnded = true
                        } else {
                            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val index = codec.dequeueOutputBuffer(info, 5000)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) converter = codec.outputFormat.converter()
                if (index < 0) continue
                val samples = try {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val pcm = converter ?: codec.outputFormat.converter().also { converter = it }
                        pcm.convert(checkNotNull(codec.getOutputBuffer(index)))
                    } else null
                } finally {
                    codec.releaseOutputBuffer(index, false)
                }
                if (samples != null) {
                    report(info.presentationTimeUs)
                    emit(samples)
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        } finally {
            codec.release()
        }
    } finally {
        extractor.release()
    }
}
