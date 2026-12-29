package com.localcaption.app.data.repository

import com.localcaption.app.R
import com.localcaption.app.localText

import androidx.room.withTransaction
import com.localcaption.app.asr.ReprocessedCue
import com.localcaption.app.data.db.AppDatabase
import com.localcaption.app.data.db.SegmentEntity
import com.localcaption.app.data.db.SessionEntity
import com.localcaption.app.data.db.SpeakerEntity
import com.localcaption.app.data.model.AsrModelType
import com.localcaption.app.data.model.AudioSourceType
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/**
 * Single entry point for persisting transcription sessions, segments and speakers.
 */
class TranscriptionRepository(private val database: AppDatabase) {

    private val sessionDao = database.sessionDao()
    private val segmentDao = database.segmentDao()
    private val speakerDao = database.speakerDao()

    // region Sessions

    fun observeSessions(): Flow<List<SessionEntity>> = sessionDao.observeAll()

    fun observeSession(sessionId: Long): Flow<SessionEntity?> =
        sessionDao.observeById(sessionId)

    suspend fun getSession(sessionId: Long): SessionEntity? =
        sessionDao.getById(sessionId)

    suspend fun createSession(
        title: String,
        audioSource: AudioSourceType,
        asrModel: AsrModelType,
        language: String = "auto",
        startedAt: Long = System.currentTimeMillis(),
    ): Long = sessionDao.insert(
        SessionEntity(
            title = title,
            startedAt = startedAt,
            audioSource = audioSource,
            asrModel = asrModel,
            language = language,
        ),
    )

    suspend fun endSession(
        sessionId: Long,
        endedAt: Long = System.currentTimeMillis(),
    ) {
        sessionDao.markEnded(sessionId, endedAt)
    }

    suspend fun renameSession(sessionId: Long, title: String) {
        sessionDao.rename(sessionId, title)
    }

    suspend fun updateSessionAudioPath(sessionId: Long, audioFilePath: String?) {
        sessionDao.updateAudioFilePath(sessionId, audioFilePath)
    }

    suspend fun deleteSession(sessionId: Long) {
        val audioPath = sessionDao.getById(sessionId)?.audioFilePath
        // Segments and speakers are removed by ON DELETE CASCADE.
        sessionDao.deleteById(sessionId)
        if (!audioPath.isNullOrBlank()) {
            runCatching { File(audioPath).delete() }
        }
    }

    suspend fun duplicateSessions(sessionIds: List<Long>): List<Long> =
        withContext(Dispatchers.IO + NonCancellable) {
            val copiedFiles = mutableListOf<File>()
            try {
                database.withTransaction {
                    sessionIds.distinct().map { id ->
                        val source = requireNotNull(sessionDao.getById(id)) { localText(R.string.file_recording_no_longer_exists) }
                        require(source.endedAt != null) { localText(R.string.file_stop_recording_first, source.title) }
                        val audio = source.audioFilePath?.takeIf { it.isNotBlank() }?.let { path ->
                            val original = File(path)
                            check(original.isFile) { localText(R.string.file_recording_file_missing_for, source.title) }
                            File.createTempFile("recording-copy-", ".wav", original.absoluteFile.parentFile)
                                .also { copy ->
                                    copiedFiles += copy
                                    original.copyTo(copy, overwrite = true)
                                }
                        }
                        val copyId = sessionDao.insert(
                            source.copy(id = 0, title = localText(R.string.file_copy, source.title), audioFilePath = audio?.absolutePath),
                        )
                        val speakerIds = speakerDao.getBySession(id).associate { speaker ->
                            speaker.id to speakerDao.insert(speaker.copy(id = 0, sessionId = copyId))
                        }
                        segmentDao.insertAll(segmentDao.getBySession(id).map { segment ->
                            segment.copy(id = 0, sessionId = copyId, speakerId = speakerIds[segment.speakerId])
                        })
                        copyId
                    }
                }
            } catch (failure: Exception) {
                copiedFiles.forEach { it.delete() }
                throw failure
            }
        }

    // endregion

    // region Segments

    fun observeSegments(sessionId: Long): Flow<List<SegmentEntity>> =
        segmentDao.observeBySession(sessionId)

    suspend fun getSegments(sessionId: Long): List<SegmentEntity> =
        segmentDao.getBySession(sessionId)

    suspend fun segmentCount(sessionId: Long): Int = segmentDao.countBySession(sessionId)

    suspend fun addSegment(segment: SegmentEntity): Long = segmentDao.insert(segment)

    suspend fun addSegment(
        sessionId: Long,
        text: String,
        startMs: Long,
        endMs: Long,
        audioSource: AudioSourceType,
        speakerId: Long? = null,
        isFinal: Boolean = true,
    ): Long = segmentDao.insert(
        SegmentEntity(
            sessionId = sessionId,
            speakerId = speakerId,
            startMs = startMs,
            endMs = endMs,
            text = text,
            isFinal = isFinal,
            audioSource = audioSource,
        ),
    )

    suspend fun addSegments(segments: List<SegmentEntity>): List<Long> =
        segmentDao.insertAll(segments)

    suspend fun updateSegmentText(segmentId: Long, text: String) {
        segmentDao.updateText(segmentId, text)
    }

    suspend fun assignSpeaker(segmentId: Long, speakerId: Long?) {
        segmentDao.assignSpeaker(segmentId, speakerId)
    }

    suspend fun clearSegments(sessionId: Long) {
        segmentDao.deleteBySession(sessionId)
    }

    suspend fun applyReprocessedCues(
        sessionId: Long,
        original: List<SegmentEntity>,
        originalSpeakers: List<SpeakerEntity>,
        cues: List<ReprocessedCue>,
        replaceSpeakers: Boolean,
    ) = database.withTransaction {
        require(cues.isNotEmpty()) { localText(R.string.file_no_captions_to_save) }
        check(sessionDao.getById(sessionId) != null) { localText(R.string.file_recording_no_longer_exists) }
        check(segmentDao.getBySession(sessionId) == original && speakerDao.getBySession(sessionId) == originalSpeakers) {
            localText(R.string.file_captions_or_speakers_changed_process_the_recording)
        }
        segmentDao.deleteBySession(sessionId)
        if (replaceSpeakers) speakerDao.deleteBySession(sessionId)
        val speakerIds = mutableMapOf<String, Long>()
        segmentDao.insertAll(cues.map { cue ->
            val speakerId = if (replaceSpeakers) {
                cue.speakerLabel?.let { label ->
                    speakerIds.getOrPut(label) { getOrCreateSpeaker(sessionId, label) }
                }
            } else {
                cue.segment.speakerId
            }
            cue.segment.copy(id = 0, sessionId = sessionId, speakerId = speakerId)
        })
    }

    // endregion

    // region Speakers

    fun observeSpeakers(sessionId: Long): Flow<List<SpeakerEntity>> =
        speakerDao.observeBySession(sessionId)

    suspend fun getSpeakers(sessionId: Long): List<SpeakerEntity> =
        speakerDao.getBySession(sessionId)

    /**
     * Returns the id of the speaker with [label] in the session, creating it if needed.
     */
    suspend fun getOrCreateSpeaker(sessionId: Long, label: String): Long {
        speakerDao.findByLabel(sessionId, label)?.let { return it.id }
        val id = speakerDao.insert(SpeakerEntity(sessionId = sessionId, label = label))
        return if (id != -1L) {
            id
        } else {
            requireNotNull(speakerDao.findByLabel(sessionId, label)) {
                "Speaker '$label' could not be created in session $sessionId"
            }.id
        }
    }

    suspend fun renameSpeaker(speakerId: Long, label: String) {
        speakerDao.rename(speakerId, label)
    }

    suspend fun deleteSpeaker(speakerId: Long) {
        speakerDao.deleteById(speakerId)
    }

    /**
     * Merges [sourceSpeakerId] into [targetSpeakerId] within [sessionId]: all segments
     * belonging to the source speaker are reassigned and the source speaker row is deleted.
     */
    suspend fun mergeSpeakers(
        sessionId: Long,
        sourceSpeakerId: Long,
        targetSpeakerId: Long,
    ) {
        if (sourceSpeakerId == targetSpeakerId) return
        database.withTransaction {
            segmentDao.reassignSpeaker(sessionId, sourceSpeakerId, targetSpeakerId)
            speakerDao.deleteById(sourceSpeakerId)
        }
    }

    /**
     * Atomically replaces all speaker assignments for [sessionId] after whole-session
     * offline re-diarization.
     */
    suspend fun replaceSessionSpeakers(
        sessionId: Long,
        segmentSpeakerLabels: Map<Long, String>,
    ) {
        database.withTransaction {
            segmentDao.clearSpeakersBySession(sessionId)
            speakerDao.deleteBySession(sessionId)
            val labelToId = mutableMapOf<String, Long>()
            for ((segmentId, label) in segmentSpeakerLabels) {
                val speakerId = labelToId.getOrPut(label) {
                    getOrCreateSpeaker(sessionId, label)
                }
                segmentDao.assignSpeaker(segmentId, speakerId)
            }
        }
    }

    // endregion
}
