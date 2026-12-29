package com.localcaption.app.service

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
    val stage: String = "正在打开录音…",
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
                    NotificationChannel(CHANNEL, "本地导入", NotificationManager.IMPORTANCE_LOW),
                )
                val notification = NotificationCompat.Builder(this@AudioImportService, CHANNEL)
                    .setSmallIcon(R.drawable.ic_tile_caption)
                    .setContentTitle("正在解析本地录音")
                    .setOngoing(true)
                    .setProgress(0, 0, true)
                    .build()
                startForeground(4212, notification, if (Build.VERSION.SDK_INT >= 35) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
                } else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                lock.acquire()
                withContext(Dispatchers.Default) { transcribe(uri) }
                current.update { it?.copy(stage = "解析完成 · 已保存到历史记录", running = false) }
            } catch (cancelled: CancellationException) {
                if (current.value?.running == true) current.value = null
                throw cancelled
            } catch (error: Exception) {
                current.value = ImportState("导入失败 · " + (error.message ?: "请检查文件格式和可用空间"), running = false)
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
        check(app.modelManager.isInstalled(settings.asrModel)) { "请先安装识别模型" }
        val title = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "本地录音"
        current.value = ImportState("正在加载识别模型…")
        TranscriptionPipeline.create(repo, settings, null, app.modelManager).use { pipeline ->
            check(pipeline.warmUp()) { "无法加载识别模型" }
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
                current.value = ImportState("正在解析录音…", telemetry = pipeline.telemetry.value,
                    smartTurn = pipeline.smartTurnTelemetry.value)
                SessionWavRecorder(file).use { recorder ->
                    val chunks = decodeRecording(this, uri) { percent ->
                        current.update { it?.copy(stage = "正在解析录音 · $percent%") }
                    }.transform { pcm ->
                        samples += pcm.size
                        require(samples <= (Int.MAX_VALUE - 36) / 2) { "录音过长，请分段导入" }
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
                check(!current.value?.captions.isNullOrEmpty()) { "未识别到语音，请检查录音或识别语言" }
                check(file.length() == 44 + samples * 2) { "录音保存不完整，请检查可用空间" }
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
        current.value = ImportState("系统允许的处理时间已用完", running = false)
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
