package com.localcaption.app.ui.history

import com.localcaption.app.R
import com.localcaption.app.speakerName
import com.localcaption.app.localText
import androidx.compose.ui.res.stringResource

import android.media.MediaPlayer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localcaption.app.asr.OfflineSessionRediarizer
import com.localcaption.app.data.db.SegmentEntity
import com.localcaption.app.data.db.SpeakerEntity
import com.localcaption.app.data.model.TranslationLanguage
import com.localcaption.app.translate.OnlineProvider
import com.localcaption.app.translate.TranslationBackendId
import com.localcaption.app.translate.TranslationResult
import com.localcaption.app.ui.common.MetaChip
import com.localcaption.app.ui.common.SpeakerBadge
import com.localcaption.app.ui.common.TranslationControlBar
import com.localcaption.app.ui.common.audioSourceLabel
import com.localcaption.app.ui.common.formatClock
import com.localcaption.app.ui.common.formatDuration
import com.localcaption.app.ui.common.formatSessionDate
import com.localcaption.app.ui.common.rememberAppContainer
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Session transcript with renaming, speaker management (rename, merge, whole-session
 * offline re-diarization), inline segment editing (text + speaker) and SRT / TXT export.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HistoryDetailScreen(
    sessionId: Long,
    onBack: () -> Unit,
    onOpenTranslate: () -> Unit = {},
) {
    val app = rememberAppContainer()
    val scope = rememberCoroutineScope()

    val settings by app.settingsRepository.uiSettings.collectAsStateWithLifecycle()
    val session by remember(app, sessionId) { app.transcriptionRepository.observeSession(sessionId) }
        .collectAsStateWithLifecycle(initialValue = null)
    val segments by remember(app, sessionId) { app.transcriptionRepository.observeSegments(sessionId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val speakers by remember(app, sessionId) { app.transcriptionRepository.observeSpeakers(sessionId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())

    var showRenameSession by remember { mutableStateOf(false) }
    var sessionTitleDraft by remember { mutableStateOf("") }
    var speakerToManage by remember { mutableStateOf<SpeakerEntity?>(null) }
    var speakerLabelDraft by remember { mutableStateOf("") }
    var showMergeDialog by remember { mutableStateOf(false) }
    var showRediarizeDialog by remember { mutableStateOf(false) }
    var rediarizing by remember { mutableStateOf(false) }
    var editingSegment by remember { mutableStateOf<SegmentEntity?>(null) }
    var segmentTextDraft by remember { mutableStateOf("") }
    var segmentSpeakerDraft by remember { mutableStateOf<Long?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }
    var duplicating by remember { mutableStateOf(false) }
    val reprocessStatus by app.recordingReprocessTasks.status.collectAsStateWithLifecycle()
    val sessionReprocess = reprocessStatus?.takeIf { it.request.session.id == sessionId }
    var showReprocess by remember(sessionId) { mutableStateOf(false) }
    var recognitionSuccess by remember(sessionId) { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    val targetLanguage = TranslationLanguage.fromCode(settings.translationTargetLanguage)
        ?: TranslationLanguage.CHINESE
    var showTranslation by remember(sessionId) { mutableStateOf(false) }
    var translationBusy by remember { mutableStateOf(false) }
    var translationProgress by remember { mutableStateOf(0) }
    var translationTotal by remember { mutableStateOf(0) }
    var translationError by remember { mutableStateOf<String?>(null) }
    var translationJob by remember { mutableStateOf<Job?>(null) }
    var showOnlineConfirm by remember { mutableStateOf(false) }
    var translationCheckKey by remember { mutableStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { translationCheckKey++ }
    val translations = remember(sessionId) { mutableStateMapOf<Long, TranslationResult>() }
    val translationReady by produceState(
        initialValue = false,
        settings.translationBackend,
        settings.translationTargetLanguage,
        settings.translationSourceLanguage,
        translationCheckKey,
    ) {
        value = app.translationManager.isReady(settings)
    }

    fun cancelTranslation() {
        translationJob?.cancel()
        translationJob = null
        translationBusy = false
    }

    fun translateMissingSegments() {
        if (translationBusy || segments.isEmpty()) return
        val missing = segments.filter { it.id !in translations }
        if (missing.isEmpty()) {
            translationBusy = false
            return
        }
        translationError = null
        translationProgress = 0
        translationTotal = missing.size
        translationBusy = true
        translationJob = scope.launch {
            val snapshot = app.settingsRepository.settings.first()
            var done = 0
            for (segment in missing) {
                if (!showTranslation) break
                val result = app.translationManager.translate(
                    text = segment.text,
                    settings = snapshot,
                    asrLanguageHint = snapshot.language,
                )
                val translated = result.getOrNull()
                if (translated == null) {
                    translationError = result.exceptionOrNull()?.message ?: localText(R.string.service_translation_failed)
                    break
                }
                translations[segment.id] = translated
                done++
                translationProgress = done
            }
            translationBusy = false
        }
    }

    fun requestTranslation() {
        if (!showTranslation) {
            showTranslation = true
        }
        if (TranslationBackendId.fromKey(settings.translationBackend).isOnline) {
            showOnlineConfirm = true
        } else {
            translateMissingSegments()
        }
    }

    DisposableEffect(Unit) {
        onDispose { translationJob?.cancel() }
    }

    LaunchedEffect(settings.translationBackend, settings.translationTargetLanguage) {
        cancelTranslation()
        translations.clear()
        if (showTranslation) {
            translateMissingSegments()
        }
    }

    LaunchedEffect(translationReady, showTranslation) {
        if (translationReady && showTranslation && translations.size < segments.size) {
            translateMissingSegments()
        }
    }

    val speakersMap = remember(speakers) { speakers.associate { it.id to it.label } }
    val audioFile = remember(session?.audioFilePath) {
        session?.audioFilePath?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isFile }
    }

    // Audio playback state synced with transcript segments.
    val listState = rememberLazyListState()
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var playbackPosMs by remember { mutableLongStateOf(0L) }
    var audioDurationMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }

    DisposableEffect(audioFile) {
        var disposed = false
        mediaPlayer = null
        audioDurationMs = 0L
        playbackPosMs = 0L
        isPlaying = false
        val player = audioFile?.let { file ->
            val pending = runCatching { MediaPlayer() }.getOrNull() ?: return@let null
            runCatching {
                pending.apply {
                    setDataSource(file.absolutePath)
                    setOnPreparedListener { ready ->
                        if (!disposed) {
                            audioDurationMs = ready.duration.toLong().coerceAtLeast(0L)
                            mediaPlayer = ready
                        }
                    }
                    setOnErrorListener { _, _, _ ->
                        if (!disposed) {
                            mediaPlayer = null
                            isPlaying = false
                            message = localText(R.string.history_cannot_play_this_recording)
                        }
                        true
                    }
                    setOnCompletionListener {
                        if (!disposed) {
                            isPlaying = false
                            playbackPosMs = audioDurationMs
                        }
                    }
                    prepareAsync()
                }
            }.onFailure { pending.release() }.getOrNull()
        }
        onDispose {
            disposed = true
            player?.release()
            if (mediaPlayer === player) {
                mediaPlayer = null
                isPlaying = false
            }
        }
    }

    LaunchedEffect(isPlaying, mediaPlayer) {
        val player = mediaPlayer ?: return@LaunchedEffect
        while (isPlaying) {
            val pos = runCatching { player.currentPosition.toLong() }.getOrDefault(playbackPosMs)
            playbackPosMs = pos.coerceAtLeast(0L)
            if (!runCatching { player.isPlaying }.getOrDefault(false)) {
                isPlaying = false
                break
            }
            delay(100L)
        }
    }

    val activeSegmentIndex by remember(sessionId) {
        derivedStateOf {
            if (!isPlaying && playbackPosMs == 0L) -1
            else playbackSegmentIndex(segments, playbackPosMs)
        }
    }
    val activeSegmentId = segments.getOrNull(activeSegmentIndex)?.id

    LaunchedEffect(activeSegmentIndex, isPlaying) {
        if (isPlaying && activeSegmentIndex >= 0 && !listState.isScrollInProgress &&
            listState.layoutInfo.visibleItemsInfo.none { it.index == activeSegmentIndex }
        ) {
            listState.animateScrollToItem(index = activeSegmentIndex)
        }
    }

    fun applySpeed(player: MediaPlayer, speed: Float) {
        runCatching {
            player.playbackParams = player.playbackParams.setSpeed(speed)
        }
    }

    fun togglePlayback() {
        val player = mediaPlayer ?: return
        if (isPlaying) {
            runCatching { player.pause() }
            isPlaying = false
        } else {
            if (audioDurationMs > 0L && playbackPosMs >= audioDurationMs - 200L) {
                runCatching { player.seekTo(0) }
                playbackPosMs = 0L
            }
            runCatching {
                player.start()
                applySpeed(player, playbackSpeed)
                isPlaying = true
            }
        }
    }

    fun seekTo(targetMs: Long, autoPlay: Boolean = false) {
        val player = mediaPlayer ?: return
        val clamped = targetMs.coerceIn(0L, audioDurationMs.coerceAtLeast(0L))
        runCatching {
            player.seekTo(clamped.toInt())
            playbackPosMs = clamped
            if (autoPlay && !isPlaying) {
                player.start()
                applySpeed(player, playbackSpeed)
                isPlaying = true
            }
        }
    }

    fun cycleSpeed() {
        val speeds = listOf(1.0f, 1.25f, 1.5f, 2.0f)
        val next = speeds[(speeds.indexOf(playbackSpeed) + 1) % speeds.size]
        playbackSpeed = next
        val player = mediaPlayer
        if (player != null && isPlaying) {
            applySpeed(player, next)
        }
    }

    recognitionSuccess?.let { result ->
        AlertDialog(
            onDismissRequest = { recognitionSuccess = null },
            title = { Text(stringResource(R.string.history_recognition_complete)) },
            text = { Text(result) },
            confirmButton = {
                TextButton(onClick = { recognitionSuccess = null }) { Text(localText(R.string.history_ok)) }
            },
        )
    }

    val recording = session
    if (showReprocess && recording != null && audioFile != null) {
        RecordingReprocessDialog(
            session = recording,
            audio = audioFile,
            original = segments,
            speakers = speakers,
            tasks = app.recordingReprocessTasks,
            status = reprocessStatus,
            repository = app.transcriptionRepository,
            onDismiss = { showReprocess = false },
            onSaved = {
                recognitionSuccess = localText(R.string.history_updated_captions_saved)
                showReprocess = false
            },
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            windowInsets = WindowInsets(0, 0, 0, 0),
            title = {
                Column {
                    Text(
                        text = session?.title ?: localText(R.string.history_recording),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    session?.let {
                        Text(
                            text = formatSessionDate(it.startedAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = localText(R.string.history_back),
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = {
                        sessionTitleDraft = session?.title.orEmpty()
                        showRenameSession = true
                    },
                ) {
                    Icon(imageVector = Icons.Filled.Edit, contentDescription = localText(R.string.history_rename))
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(imageVector = Icons.Filled.MoreVert, contentDescription = localText(R.string.history_more))
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(localText(R.string.history_reprocess_audio)) },
                            enabled = session?.endedAt != null && audioFile != null && !rediarizing &&
                                (reprocessStatus == null || sessionReprocess != null),
                            onClick = {
                                menuExpanded = false
                                cancelTranslation()
                                showReprocess = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(localText(R.string.history_make_a_copy)) },
                            enabled = session?.endedAt != null && !duplicating,
                            onClick = {
                                menuExpanded = false
                                duplicating = true
                                scope.launch {
                                    try {
                                        app.transcriptionRepository.duplicateSessions(listOf(sessionId))
                                        message = localText(R.string.history_copy_created)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        message = localText(R.string.history_could_not_copy, failure.message ?: localText(R.string.unknown_error))
                                    } finally {
                                        duplicating = false
                                    }
                                }
                            },
                        )
                    }
                }
                HistoryShareButton(listOfNotNull(session), onError = { message = it })
            },
        )

        session?.let { current ->
            val duration = current.endedAt?.let { it - current.startedAt }
                ?: (System.currentTimeMillis() - current.startedAt)
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MetaChip(
                    text = audioSourceLabel(current.audioSource),
                    icon = Icons.Filled.Mic,
                )
                MetaChip(
                    text = current.asrModel.displayName,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                MetaChip(
                    text = formatDuration(duration),
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        TranslationControlBar(
            title = localText(R.string.history_show_translation),
            enabled = showTranslation,
            ready = translationReady,
            target = targetLanguage,
            sourceLabel = translations.values.lastOrNull()?.sourceLanguage?.displayName,
            statusText = translationError ?: if (translationBusy) {
                localText(R.string.history_translated, translationProgress, translationTotal)
            } else {
                null
            },
            onEnabledChange = { enabled ->
                if (enabled) {
                    requestTranslation()
                } else {
                    cancelTranslation()
                    showTranslation = false
                }
            },
            onTargetChange = { language ->
                scope.launch {
                    app.settingsRepository.updateTranslationTargetLanguage(language.code)
                }
            },
            onOpenTranslation = onOpenTranslate,
            actionLabel = if (translationBusy) {
                localText(R.string.history_translating, translationProgress, translationTotal)
            } else {
                localText(R.string.history_translate_all)
            },
            actionEnabled = translationReady && !translationBusy && segments.isNotEmpty(),
            onAction = { requestTranslation() },
            actionProgress = if (translationBusy && translationTotal > 0) {
                translationProgress.toFloat() / translationTotal.toFloat()
            } else {
                null
            },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )

        message?.let { text ->
            Text(
                text = text,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        if (segments.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item(key = "action-rediarize") {
                    AssistChip(
                        onClick = {
                            if (rediarizing) return@AssistChip
                            if (audioFile == null) {
                                message = localText(R.string.history_no_audio_was_saved_you_can_rename)
                            } else {
                                showRediarizeDialog = true
                            }
                        },
                        enabled = !rediarizing && sessionReprocess == null,
                        leadingIcon = {
                            if (rediarizing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        },
                        label = { Text(if (rediarizing) localText(R.string.history_analyzing) else localText(R.string.history_identify_speakers)) },
                    )
                }

                if (speakers.size >= 2) {
                    item(key = "action-merge") {
                        AssistChip(
                            onClick = { showMergeDialog = true },
                            enabled = !rediarizing,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.MergeType,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text(stringResource(R.string.history_merge_speakers)) },
                        )
                    }
                }

                items(items = speakers, key = { it.id }) { speaker ->
                    AssistChip(
                        onClick = {
                            speakerToManage = speaker
                            speakerLabelDraft = speakerName(speaker.label)
                        },
                        label = { Text(speakerName(speaker.label)) },
                    )
                }
            }
        }

        sessionReprocess?.let { status ->
            TextButton(onClick = { showReprocess = true }) { Text(status.summary) }
        }
        HorizontalDivider()

        if (segments.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.history_no_captions_yet),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(items = segments, key = { it.id }) { segment ->
                    SegmentRow(
                        segment = segment,
                        speakerLabel = segment.speakerId?.let { speakersMap[it] },
                        isActive = segment.id == activeSegmentId,
                        canSeek = mediaPlayer != null,
                        translation = if (showTranslation) translations[segment.id] else null,
                        translationEnabled = showTranslation,
                        translationReady = translationReady,
                        translationPending = translationBusy && translations[segment.id] == null,
                        onSeek = { seekTo(segment.startMs, autoPlay = true) },
                        onEdit = {
                            editingSegment = segment
                            segmentTextDraft = segment.text
                            segmentSpeakerDraft = segment.speakerId
                        },
                    )
                }
            }
        }

        if (mediaPlayer != null && audioDurationMs > 0L) {
            HorizontalDivider()
            AudioPlayerBar(
                isPlaying = isPlaying,
                readPosition = { playbackPosMs },
                durationMs = audioDurationMs,
                speed = playbackSpeed,
                onTogglePlay = { togglePlayback() },
                onSeek = { seekTo(it, autoPlay = false) },
                onCycleSpeed = { cycleSpeed() },
            )
        }
    }

    if (showRenameSession) {
        AlertDialog(
            onDismissRequest = { showRenameSession = false },
            title = { Text(stringResource(R.string.history_rename_recording)) },
            text = {
                OutlinedTextField(
                    value = sessionTitleDraft,
                    onValueChange = { sessionTitleDraft = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.history_title)) },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val title = sessionTitleDraft.trim()
                        showRenameSession = false
                        if (title.isNotEmpty()) {
                            scope.launch {
                                runCatching {
                                    app.transcriptionRepository.renameSession(sessionId, title)
                                }.onSuccess {
                                    message = localText(R.string.history_renamed)
                                }.onFailure {
                                    message = localText(R.string.history_could_not_rename, it.message ?: localText(R.string.unknown_error))
                                }
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.history_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameSession = false }) { Text(localText(R.string.service_cancel)) }
            },
        )
    }

    speakerToManage?.let { speaker ->
        val otherSpeakers = speakers.filter { it.id != speaker.id }
        AlertDialog(
            onDismissRequest = { speakerToManage = null },
            title = { Text(stringResource(R.string.history_manage, speakerName(speaker.label))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.history_renaming_updates_all_captions_for_this_speaker),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = speakerLabelDraft,
                        onValueChange = { speakerLabelDraft = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.history_speaker_name)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (otherSpeakers.isNotEmpty()) {
                        HorizontalDivider()
                        Text(
                            text = stringResource(R.string.history_or_merge_into),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            otherSpeakers.forEach { target ->
                                AssistChip(
                                    onClick = {
                                        speakerToManage = null
                                        scope.launch {
                                            runCatching {
                                                app.transcriptionRepository.mergeSpeakers(
                                                    sessionId = sessionId,
                                                    sourceSpeakerId = speaker.id,
                                                    targetSpeakerId = target.id,
                                                )
                                            }.onSuccess {
                                                message = localText(R.string.history_merged_into, speakerName(speaker.label), speakerName(target.label))
                                            }.onFailure {
                                                message = localText(R.string.history_merge_failed, it.message ?: localText(R.string.unknown_error))
                                            }
                                        }
                                    },
                                    label = { Text(speakerName(target.label)) },
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val label = speakerLabelDraft.trim()
                        speakerToManage = null
                        if (label.isNotEmpty() && label != speakerName(speaker.label)) {
                            scope.launch {
                                runCatching {
                                    app.transcriptionRepository.renameSpeaker(speaker.id, label)
                                }.onSuccess {
                                    message = localText(R.string.history_renamed_to, label)
                                }.onFailure {
                                    message = localText(R.string.history_could_not_rename, it.message ?: localText(R.string.unknown_error))
                                }
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.history_save_name))
                }
            },
            dismissButton = {
                TextButton(onClick = { speakerToManage = null }) { Text(localText(R.string.service_cancel)) }
            },
        )
    }

    if (showMergeDialog && speakers.size >= 2) {
        MergeSpeakersDialog(
            speakers = speakers,
            onMerge = { source, target ->
                showMergeDialog = false
                scope.launch {
                    runCatching {
                        app.transcriptionRepository.mergeSpeakers(
                            sessionId = sessionId,
                            sourceSpeakerId = source.id,
                            targetSpeakerId = target.id,
                        )
                    }.onSuccess {
                        message = localText(R.string.history_merged_into, speakerName(source.label), speakerName(target.label))
                    }.onFailure {
                        message = localText(R.string.history_merge_failed, it.message ?: localText(R.string.unknown_error))
                    }
                }
            },
            onDismiss = { showMergeDialog = false },
        )
    }

    if (showRediarizeDialog && audioFile != null) {
        RediarizeDialog(
            initialThreshold = (settings.diarizationThreshold - 0.10f).coerceIn(0.30f, 0.70f),
            onConfirm = { expectedCount, threshold ->
                showRediarizeDialog = false
                cancelTranslation()
                rediarizing = true
                message = localText(R.string.history_reading_audio_and_identifying_speakers)
                scope.launch {
                    try {
                        val rediarized = OfflineSessionRediarizer.rediarize(
                            audioFile = audioFile,
                            segments = segments,
                            modelManager = app.modelManager,
                            expectedSpeakers = expectedCount,
                            similarityThreshold = threshold,
                            onProgress = { status -> withContext(Dispatchers.Main) { message = status } },
                        ).getOrThrow()
                        app.transcriptionRepository.replaceSessionSpeakers(
                            sessionId = sessionId,
                            segmentSpeakerLabels = rediarized.segmentToSpeakerLabel,
                        )
                        message = null
                        recognitionSuccess = localText(R.string.history_speakers_identified, rediarized.speakerCount)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: OutOfMemoryError) {
                        message = localText(R.string.history_not_enough_memory_stop_live_captions_or)
                    } catch (err: Exception) {
                        message = localText(R.string.history_analysis_failed, err.message ?: localText(R.string.unknown_error))
                    } finally {
                        rediarizing = false
                    }
                }
            },
            onDismiss = { showRediarizeDialog = false },
        )
    }

    editingSegment?.let { segment ->
        AlertDialog(
            onDismissRequest = { editingSegment = null },
            title = { Text(stringResource(R.string.history_edit_caption, formatClock(segment.startMs))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = segmentTextDraft,
                        onValueChange = { segmentTextDraft = it },
                        label = { Text(stringResource(R.string.history_transcript)) },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (speakers.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.history_speaker),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            speakers.forEach { sp ->
                                FilterChip(
                                    selected = segmentSpeakerDraft == sp.id,
                                    onClick = { segmentSpeakerDraft = sp.id },
                                    label = { Text(speakerName(sp.label)) },
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val text = segmentTextDraft.trim()
                        val newSpeakerId = segmentSpeakerDraft
                        editingSegment = null
                        scope.launch {
                            runCatching {
                                if (text.isNotEmpty() && text != segment.text) {
                                    app.transcriptionRepository.updateSegmentText(segment.id, text)
                                    translations.remove(segment.id)
                                }
                                if (newSpeakerId != segment.speakerId) {
                                    app.transcriptionRepository.assignSpeaker(segment.id, newSpeakerId)
                                }
                            }.onSuccess {
                                message = localText(R.string.history_caption_updated)
                            }.onFailure {
                                message = localText(R.string.history_update_failed, it.message ?: localText(R.string.unknown_error))
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.history_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingSegment = null }) { Text(localText(R.string.service_cancel)) }
            },
        )
    }

    if (showOnlineConfirm) {
        val provider = OnlineProvider.fromKey(settings.onlineProvider)
        AlertDialog(
            onDismissRequest = { showOnlineConfirm = false },
            title = { Text(stringResource(R.string.history_use_online_translation)) },
            text = {
                Text(
                    localText(R.string.history_this_will_send_captions_from_this_recording, segments.size, provider.displayName) +
                        localText(R.string.history_for_translation_continue),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showOnlineConfirm = false
                        translateMissingSegments()
                    },
                ) {
                    Text(stringResource(R.string.history_continue))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showOnlineConfirm = false
                        showTranslation = false
                    },
                ) {
                    Text(stringResource(R.string.service_cancel))
                }
            },
        )
    }
}

@Composable
private fun MergeSpeakersDialog(
    speakers: List<SpeakerEntity>,
    onMerge: (source: SpeakerEntity, target: SpeakerEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    var sourceId by remember(speakers) { mutableStateOf(speakers.last().id) }
    var targetId by remember(speakers) { mutableStateOf(speakers.first().id) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_merge_speakers)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.history_select_a_speaker_to_merge),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    speakers.forEach { sp ->
                        FilterChip(
                            selected = sourceId == sp.id,
                            onClick = {
                                sourceId = sp.id
                                if (targetId == sp.id) {
                                    targetId = speakers.first { it.id != sp.id }.id
                                }
                            },
                            label = { Text(speakerName(sp.label)) },
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.history_merge_into),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    speakers.filter { it.id != sourceId }.forEach { sp ->
                        FilterChip(
                            selected = targetId == sp.id,
                            onClick = { targetId = sp.id },
                            label = { Text(speakerName(sp.label)) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val src = speakers.firstOrNull { it.id == sourceId }
                    val dst = speakers.firstOrNull { it.id == targetId }
                    if (src != null && dst != null && src.id != dst.id) {
                        onMerge(src, dst)
                    }
                },
            ) {
                Text(stringResource(R.string.history_merge))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(localText(R.string.service_cancel)) }
        },
    )
}

@Composable
private fun RediarizeDialog(
    initialThreshold: Float,
    onConfirm: (expectedSpeakers: Int?, threshold: Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val countOptions = listOf<Pair<Int?, String>>(
        null to localText(R.string.history_auto),
        2 to localText(R.string.history_2),
        3 to localText(R.string.history_3),
        4 to localText(R.string.history_4),
        5 to localText(R.string.history_5),
    )
    var selectedCount by remember { mutableStateOf<Int?>(null) }
    var threshold by remember { mutableFloatStateOf(initialThreshold) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_identify_speakers_again)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.history_the_app_reduces_background_noise_and_compares),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.history_expected_speakers),
                    style = MaterialTheme.typography.labelLarge,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    countOptions.forEach { (count, label) ->
                        FilterChip(
                            selected = selectedCount == count,
                            onClick = { selectedCount = count },
                            label = { Text(label) },
                        )
                    }
                }
                if (selectedCount == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.history_merge_threshold_lower_values_merge_more_voices),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = String.format(Locale.US, "%.2f", threshold),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Slider(
                        value = threshold,
                        onValueChange = { threshold = it },
                        valueRange = 0.25f..0.80f,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selectedCount, threshold) }) {
                Text(stringResource(R.string.history_analyze))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(localText(R.string.service_cancel)) }
        },
    )
}

@Composable
private fun AudioPlayerBar(
    isPlaying: Boolean,
    readPosition: () -> Long,
    durationMs: Long,
    speed: Float,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onCycleSpeed: () -> Unit,
) {
    val positionMs = readPosition()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledIconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) localText(R.string.history_pause_audio) else localText(R.string.history_play_audio),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Slider(
                        value = positionMs.coerceIn(0L, durationMs).toFloat(),
                        onValueChange = { onSeek(it.toLong()) },
                        valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatClock(positionMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = formatClock(durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                AssistChip(
                    onClick = onCycleSpeed,
                    label = {
                        Text(
                            text = String.format(Locale.US, "%.2gx", speed),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun SegmentRow(
    segment: SegmentEntity,
    speakerLabel: String?,
    isActive: Boolean,
    canSeek: Boolean,
    translation: TranslationResult?,
    translationEnabled: Boolean,
    translationReady: Boolean,
    translationPending: Boolean,
    onSeek: () -> Unit,
    onEdit: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = if (canSeek) onSeek else onEdit),
        shape = RoundedCornerShape(14.dp),
        color = if (isActive) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = if (isActive) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
        tonalElevation = if (isActive) 3.dp else 1.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                modifier = Modifier
                    .width(48.dp)
                    .padding(top = 2.dp),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = formatClock(segment.startMs),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                    color = if (isActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                if (canSeek) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = localText(R.string.history_play_from_here),
                        tint = if (isActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        },
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val speaker = speakerLabel?.takeIf { it.isNotBlank() }
                if (speaker != null) {
                    SpeakerBadge(speaker)
                }
                val translated = translation?.text?.takeIf { it.isNotBlank() }
                if (translated != null) {
                    Text(
                        text = translated,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isActive) FontWeight.Medium else FontWeight.Normal,
                        color = if (isActive) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                    Text(
                        text = "${translation.sourceLanguage.displayName}：${segment.text}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = segment.text,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isActive) FontWeight.Medium else FontWeight.Normal,
                        color = if (isActive) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                    if (translationEnabled && translationReady && translationPending) {
                        Text(
                            text = stringResource(R.string.service_translating),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            IconButton(
                onClick = onEdit,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = localText(R.string.history_edit_caption_284),
                    tint = if (isActive) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
