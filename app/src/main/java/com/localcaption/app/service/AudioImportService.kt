package com.localcaption.app.service

import com.localcaption.app.localText

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.OpenableColumns
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.localcaption.app.LocalCaptionApp
import com.localcaption.app.R
import com.localcaption.app.asr.LiveCaption
import com.localcaption.app.asr.InferenceTelemetry
import com.localcaption.app.asr.smartturn.SmartTurnTelemetry
import com.localcaption.app.asr.TranscriptionPipeline
import com.localcaption.app.audio.AudioCaptureSource
import com.localcaption.app.audio.SessionWavRecorder
import com.localcaption.app.audio.decodeRecording
import com.localcaption.app.data.model.AudioSourceType
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class ImportState(
    val stage: String = localText(R.string.service_opening_recording),
    val captions: List<LiveCaption> = emptyList(),
    val running: Boolean = true,
    val telemetry: InferenceTelemetry? = null,
    val smartTurn: SmartTurnTelemetry? = null,
)

class AudioImportService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var work: Job? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCEL) {
            work?.cancel()
            if (work == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        val uri = intent?.data
        if (uri == null || work?.isActive == true) return START_NOT_STICKY
        work = scope.launch {
            val lock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:audio-import")
            try {
                getSystemService(NotificationManager::class.java).createNotificationChannel(
                    NotificationChannel(CHANNEL, localText(R.string.service_import), NotificationManager.IMPORTANCE_LOW),
                )
                val notification = NotificationCompat.Builder(this@AudioImportService, CHANNEL)
                    .setSmallIcon(R.drawable.ic_tile_caption)
                    .setContentTitle(localText(R.string.service_transcribing_local_recording))
                    .setOngoing(true)
                    .setProgress(0, 0, true)
                    .build()
                startForeground(4212, notification, if (Build.VERSION.SDK_INT >= 35) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
                } else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                lock.acquire()
                withContext(Dispatchers.Default) { transcribe(uri) }
                current.update { it?.copy(stage = localText(R.string.service_done_saved_to_history), running = false) }
            } catch (cancelled: CancellationException) {
                if (current.value?.running == true) current.value = null
                throw cancelled
            } catch (error: Exception) {
                current.value = ImportState(localText(R.string.service_import_failed) + (error.message ?: localText(R.string.service_check_the_format_and_available_storage)), running = false)
            } finally {
                if (lock.isHeld) lock.release()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun transcribe(uri: Uri) {
        val app = LocalCaptionApp.from(this)
        val repo = app.transcriptionRepository
        val settings = app.settingsRepository.settings.first().copy(audioSource = AudioSourceType.LOCAL_FILE)
        check(app.modelManager.isInstalled(settings.asrModel)) { localText(R.string.service_install_a_speech_model_first) }
        val title = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: localText(R.string.service_local_recording)
        current.value = ImportState(localText(R.string.service_loading_speech_model))
        TranscriptionPipeline.create(repo, settings, null, app.modelManager).use { pipeline ->
            check(pipeline.warmUp()) { localText(R.string.service_could_not_load_speech_model) }
            val start = System.currentTimeMillis()
            val id = withContext(NonCancellable) {
                repo.createSession(title, settings.audioSource, settings.asrModel, settings.language, start)
            }
            val file = SessionWavRecorder.fileForSession(this, id)
            try {
                var samples = 0L
                fun publishRuntime() {
                    val asr = pipeline.telemetry.value
                    val smartTurn = pipeline.smartTurnTelemetry.value
                    val previous = current.value ?: return
                    if (previous.telemetry != asr || previous.smartTurn != smartTurn) {
                        current.update { it?.copy(telemetry = asr, smartTurn = smartTurn) }
                    }
                }
                current.value = ImportState(localText(R.string.service_transcribing_recording), telemetry = pipeline.telemetry.value,
                    smartTurn = pipeline.smartTurnTelemetry.value)
                SessionWavRecorder(file).use { recorder ->
                    val chunks = decodeRecording(this, uri) { percent ->
                        current.update { it?.copy(stage = localText(R.string.service_transcribing, percent)) }
                    }.transform { pcm ->
                        samples += pcm.size
                        require(samples <= (Int.MAX_VALUE - 36) / 2) { localText(R.string.service_recording_too_long_import_it_in_parts) }
                        recorder.append(pcm)
                        // Limit VAD updates to 32 ms even for large WAV packets.
                        for (offset in pcm.indices step 512) {
                            currentCoroutineContext().ensureActive()
                            emit(if (pcm.size <= 512) pcm else pcm.copyOfRange(offset, minOf(offset + 512, pcm.size)))
                            publishRuntime()
                        }
                    }
                    pipeline.importAudio(id, chunks) { caption ->
                        publishRuntime()
                        current.update { it?.copy(captions = it.captions + caption) }
                    }
                    publishRuntime()
                }
                check(!current.value?.captions.isNullOrEmpty()) { localText(R.string.service_no_speech_detected_check_the_recording_and) }
                check(file.length() == 44 + samples * 2) { localText(R.string.service_could_not_save_the_full_recording_check) }
                repo.updateSessionAudioPath(id, file.absolutePath)
                repo.endSession(id, start + samples * 1000 / AudioCaptureSource.SAMPLE_RATE)
            } catch (failure: Throwable) {
                withContext(NonCancellable) {
                    file.delete()
                    repo.deleteSession(id)
                }
                throw failure
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        current.value = ImportState(localText(R.string.service_processing_time_limit_reached), running = false)
        work?.cancel()
        stopSelf(startId)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "audio_import"
        private const val CANCEL = "com.localcaption.app.CANCEL_IMPORT"
        private val current = MutableStateFlow<ImportState?>(null)
        internal val state = current.asStateFlow()

        fun start(context: Context, uri: Uri) {
            if (current.value != null) return
            current.value = ImportState()
            try {
                ContextCompat.startForegroundService(context, Intent(context, AudioImportService::class.java).setData(uri))
            } catch (failure: Exception) {
                current.value = null
                throw failure
            }
        }

        fun cancel(context: Context) {
            context.startService(Intent(context, AudioImportService::class.java).setAction(CANCEL))
        }

        fun dismiss() {
            if (current.value?.running == false) current.value = null
        }
    }
}
