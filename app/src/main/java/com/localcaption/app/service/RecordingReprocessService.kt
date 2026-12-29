package com.localcaption.app.service

import com.localcaption.app.localText

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.localcaption.app.LocalCaptionApp
import com.localcaption.app.MainActivity
import com.localcaption.app.R
import com.localcaption.app.asr.OfflineRecordingReprocessor
import com.localcaption.app.asr.ReprocessOptions
import com.localcaption.app.asr.ReprocessedCue
import com.localcaption.app.data.db.SegmentEntity
import com.localcaption.app.data.db.SessionEntity
import com.localcaption.app.data.db.SpeakerEntity
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ReprocessRequest(
    val session: SessionEntity,
    val audio: File,
    val original: List<SegmentEntity>,
    val speakers: List<SpeakerEntity>,
    val options: ReprocessOptions,
)

internal data class ReprocessStatus(
    val request: ReprocessRequest,
    val running: Boolean = true,
    val inBackground: Boolean = false,
    val stage: String = localText(R.string.service_opening_recording),
    val cueCount: Int = 0,
    val preview: List<ReprocessedCue> = emptyList(),
    val error: String? = null,
) {
    val ready: Boolean get() = !running && error == null
    val summary: String get() = when {
        ready -> localText(R.string.service_ready_for_review)
        error != null -> localText(R.string.service_processing_failed_tap_for_details)
        inBackground -> localText(R.string.service_in_background, stage)
        else -> localText(R.string.service_processing, stage)
    }
}

/** Main-thread state shared by the foreground service and the history screens. */
internal class RecordingReprocessTasks(private val context: Context) {
    private val current = MutableStateFlow<ReprocessStatus?>(null)
    val status = current.asStateFlow()

    fun start(request: ReprocessRequest) {
        check(current.value == null) { localText(R.string.service_finish_or_close_the_current_job_first) }
        current.value = ReprocessStatus(request)
        try {
            ContextCompat.startForegroundService(context, Intent(context, RecordingReprocessService::class.java))
        } catch (failure: Exception) {
            current.value = null
            throw failure
        }
    }

    fun moveToBackground(request: ReprocessRequest) =
        update(request) { it.copy(inBackground = true) }

    fun cancel(request: ReprocessRequest) {
        if (current.value?.takeIf { it.running }?.request !== request) return
        context.startService(Intent(context, RecordingReprocessService::class.java).setAction(ACTION_CANCEL))
    }

    fun clear(request: ReprocessRequest) {
        if (current.value?.request !== request) return
        current.value = null
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }

    fun update(request: ReprocessRequest, transform: (ReprocessStatus) -> ReprocessStatus) {
        val active = current.value ?: return
        if (active.request === request) current.value = transform(active)
    }
}

class RecordingReprocessService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val app by lazy { LocalCaptionApp.from(this) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var work: Job? = null
    private var active: ReprocessRequest? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            work?.cancel()
            return START_NOT_STICKY
        }
        if (active != null) return START_NOT_STICKY
        val status = app.recordingReprocessTasks.status.value?.takeIf { it.running }
        if (status == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val request = status.request
        active = request
        Log.i(TAG, "Starting reprocessing: session=${request.session.id}, options=${request.options}")
        try {
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, localText(R.string.service_recording_processing), NotificationManager.IMPORTANCE_LOW),
            )
            val serviceType = if (Build.VERSION.SDK_INT >= 35) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            }
            // AndroidX Core 1.15 masks out mediaProcessing before calling the platform.
            startForeground(NOTIFICATION_ID, notification(status), serviceType)
        } catch (failure: Exception) {
            Log.e(TAG, "Could not start foreground service", failure)
            app.recordingReprocessTasks.update(request) {
                it.copy(running = false, error = failure.message ?: localText(R.string.service_could_not_start_processing))
            }
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val updates = scope.launch {
            app.recordingReprocessTasks.status.distinctUntilChangedBy { it?.summary }.collect { latest ->
                if (latest != null && latest.request === request && latest.running && notifications.areNotificationsEnabled()) {
                    notifications.notify(NOTIFICATION_ID, notification(latest))
                }
            }
        }
        work = scope.launch {
            val tasks = app.recordingReprocessTasks
            val cues = mutableListOf<ReprocessedCue>()
            var lastLoggedStage: String? = null
            val powerManager = getSystemService(PowerManager::class.java)
            val wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:recording-reprocess")
            try {
                wakeLock.acquire()
                OfflineRecordingReprocessor.process(
                    request.session, request.audio, request.original, request.options, app.modelManager,
                    onStage = { stage ->
                        val stageName = stage.substringBefore(" · ")
                        if (stageName != lastLoggedStage) {
                            Log.i(TAG, stageName)
                            lastLoggedStage = stageName
                        }
                        withContext(Dispatchers.Main.immediate) {
                            tasks.update(request) { it.copy(stage = stage) }
                        }
                    },
                ) { cue ->
                    cues.add(cue)
                    val recent = cues.takeLast(12)
                    withContext(Dispatchers.Main.immediate) {
                        tasks.update(request) { it.copy(cueCount = cues.size, preview = recent) }
                    }
                }
                check(cues.isNotEmpty()) { localText(R.string.service_no_captions_detected_to_save) }
                tasks.update(request) { it.copy(running = false, preview = cues.toList()) }
            } catch (cancelled: CancellationException) {
                if (tasks.status.value?.takeIf { it.running }?.request === request) tasks.clear(request)
                throw cancelled
            } catch (failure: OutOfMemoryError) {
                Log.e(TAG, "Out of memory during reprocessing", failure)
                tasks.update(request) {
                    it.copy(running = false, preview = emptyList(), error = localText(R.string.service_not_enough_memory_close_other_apps_and))
                }
            } catch (failure: Exception) {
                Log.e(TAG, "Reprocessing failed", failure)
                tasks.update(request) {
                    it.copy(running = false, preview = emptyList(), error = failure.message ?: localText(R.string.service_processing_failed))
                }
            } finally {
                if (wakeLock.isHeld) wakeLock.release()
                updates.cancel()
                stopForeground(STOP_FOREGROUND_REMOVE)
                val result = tasks.status.value?.takeIf { it.request === request && it.inBackground }
                if (result != null && notifications.areNotificationsEnabled()) {
                    notifications.notify(NOTIFICATION_ID, notification(result))
                }
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        active?.let { request ->
            app.recordingReprocessTasks.update(request) {
                it.copy(running = false, preview = emptyList(), error = localText(R.string.service_background_processing_time_limit_reached))
            }
        }
        work?.cancel()
        stopSelf(startId)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(status: ReprocessStatus): android.app.Notification {
        val open = Intent(this, MainActivity::class.java)
            .setAction(MainActivity.ACTION_OPEN_REPROCESS)
            .putExtra(MainActivity.EXTRA_REPROCESS_SESSION, status.request.session.id)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(
            this, NOTIFICATION_ID, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_caption)
            .setContentTitle(status.request.session.title)
            .setContentText(status.summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(status.summary))
            .setContentIntent(pending)
            .setOnlyAlertOnce(true)
            .setOngoing(status.running)
            .setAutoCancel(!status.running)
            .setProgress(0, 0, status.running)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }
}

private const val TAG = "RecordingReprocess"
private const val CHANNEL_ID = "recording_reprocess"
private const val NOTIFICATION_ID = 4211
private const val ACTION_CANCEL = "com.localcaption.app.CANCEL_RECORDING_REPROCESS"
