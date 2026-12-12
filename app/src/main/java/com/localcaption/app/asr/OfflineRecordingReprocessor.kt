package com.localcaption.app.asr

import com.localcaption.app.audio.AudioCaptureSource
import com.localcaption.app.audio.RecordingPcmReader
import com.localcaption.app.data.db.SegmentEntity
import com.localcaption.app.data.db.SessionEntity
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class ReprocessOptions(
    val text: Boolean,
    val boundaries: Boolean,
    val speakers: Boolean,
    val expectedSpeakers: Int? = null,
)

data class ReprocessedCue(val segment: SegmentEntity, val speakerLabel: String?)

object OfflineRecordingReprocessor {
    private const val RATE = AudioCaptureSource.SAMPLE_RATE
    private const val SILENCE_MS = 850
    private const val MAX_CONTEXT_MS = 20_000

    suspend fun process(
        session: SessionEntity,
        audio: File,
        original: List<SegmentEntity>,
        options: ReprocessOptions,
        models: ModelManager,
        onStage: suspend (String) -> Unit,
        onCue: suspend (ReprocessedCue) -> Unit,
    ) = withContext(Dispatchers.Default) {
        require(options.text || options.boundaries || options.speakers)
        val recognize = options.text || options.boundaries
        val samples = if (recognize) RecordingPcmReader(audio) else null
        try {
            val source = if (options.boundaries) {
                val vadModel = models.sileroVadFile()
                val vad = vadModel?.let {
                    SherpaOnnxBridge.createVad(
                        it, silenceMs = SILENCE_MS, maxSpeechMs = MAX_CONTEXT_MS,
                    )
                }
                val pcm = checkNotNull(samples)
                VadSegmenter(vadSilenceMs = SILENCE_MS, maxSegmentDurationMs = MAX_CONTEXT_MS, vadHandle = vad).use { segmenter ->
                    buildList {
                        fun append(speech: List<SpeechSegment>) {
                            speech.forEach {
                                add(SegmentEntity(
                                    sessionId = session.id,
                                    startMs = it.startMs,
                                    endMs = it.endMs,
                                    text = "",
                                    audioSource = session.audioSource,
                                ))
                            }
                        }
                        for (start in 0 until pcm.size step RATE) {
                            ensureActive()
                            if (start % (RATE * 5) == 0) {
                                onStage("正在查找语音边界 · ${start * 100L / pcm.size}%")
                            }
                            append(segmenter.process(pcm.read(start, minOf(start + RATE, pcm.size))))
                        }
                        append(segmenter.flush())
                    }
                }
            } else {
                original
            }
            require(source.isNotEmpty()) { "没有可处理的语音" }
            val diarization = if (options.speakers) {
                onStage("正在分析说话人")
                OfflineSessionRediarizer.rediarize(
                    audio, source, models,
                    expectedSpeakers = options.expectedSpeakers,
                    detectTurns = options.boundaries,
                    onProgress = onStage,
                ).getOrThrow()
            } else {
                null
            }
            val windows = diarization?.speakerWindows.orEmpty()
            val changes = windows.zipWithNext().mapNotNull { (before, after) ->
                if (before.label == after.label) null
                else (before.centerMs + after.centerMs) / 2
            }
            val engine = if (recognize) {
                SherpaAsrEngine(
                    session.asrModel, models.modelDir(session.asrModel),
                    defaultLanguage = session.language,
                )
            } else {
                null
            }
            try {
                if (engine != null) onStage("正在加载文字识别模型")
                check(engine == null || engine.warmUp()) { "原录音的识别模型不可用，请在模型管理中安装" }
                source.forEachIndexed { index, cue ->
                    onStage(if (recognize) "正在识别文字 · ${index + 1}/${source.size}" else "正在生成字幕预览")
                    val boundaries = listOf(cue.startMs) +
                        changes.filter { it > cue.startMs && it < cue.endMs }.distinct() + cue.endMs
                    boundaries.zipWithNext().forEach { (start, end) ->
                        ensureActive()
                        val midpoint = (start + end) / 2
                        val label = if (windows.isNotEmpty()) {
                            windows.minByOrNull { kotlin.math.abs(it.centerMs - midpoint) }?.label
                        } else {
                            diarization?.segmentToSpeakerLabel?.get(cue.id)
                        }
                        val text = if (engine != null && samples != null) {
                            val first = (start * RATE / 1000).coerceIn(0, samples.size.toLong()).toInt()
                            val last = (end * RATE / 1000).coerceIn(first.toLong(), samples.size.toLong()).toInt()
                            engine.transcribe(samples.read(first, last), RATE, session.language).text
                        } else {
                            cue.text
                        }
                        if (text.isNotBlank()) {
                            val oldSpeaker = if (options.boundaries && !options.speakers) {
                                original.firstOrNull { midpoint >= it.startMs && midpoint < it.endMs }?.speakerId
                            } else {
                                cue.speakerId
                            }
                            onCue(ReprocessedCue(
                                cue.copy(startMs = start, endMs = end, text = text, speakerId = oldSpeaker),
                                label,
                            ))
                        }
                    }
                }
            } finally {
                engine?.close()
            }
        } finally {
            samples?.close()
        }
    }
}
