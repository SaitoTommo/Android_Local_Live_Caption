package com.localcaption.app.ui.live

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localcaption.app.R
import com.localcaption.app.asr.AudioPipelineDiagnostics
import com.localcaption.app.asr.InferenceTelemetry
import com.localcaption.app.asr.LiveCaption
import com.localcaption.app.asr.ModelManager
import com.localcaption.app.asr.smartturn.SmartTurnStatus
import com.localcaption.app.asr.smartturn.SmartTurnTelemetry
import com.localcaption.app.data.model.AsrModelType
import com.localcaption.app.data.model.AudioSourceType
import com.localcaption.app.data.model.TranslationLanguage
import com.localcaption.app.data.prefs.AppSettings
import com.localcaption.app.service.CaptionForegroundService
import com.localcaption.app.service.CaptionForegroundService.Companion.ServiceStateHolder
import com.localcaption.app.service.CompletedSessionPrompt
import com.localcaption.app.translate.TranslationBackendId
import com.localcaption.app.ui.common.SpeakerBadge
import com.localcaption.app.ui.common.formatDuration
import com.localcaption.app.ui.common.rememberAppContainer
import com.localcaption.app.ui.theme.SpeakerPalette
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateMapOf
import com.localcaption.app.service.AudioImportService
import com.localcaption.app.translate.TranslationResult

private val LiveActiveGreen = Color(0xFF2FBF8F)

/**
 * Live caption screen: clean header with live status pill, collapsible engine & translation
 * configuration card, spacious real-time caption stage, and thumb-friendly bottom control dock.
 *
 * @param quickOverlayRequest incremented by [com.localcaption.app.MainActivity] when the
 * launcher shortcut or Quick Settings tile fires; the screen then starts a session and
 * turns the floating overlay on
 */
@Composable
fun LiveScreen(
    onOpenModels: () -> Unit,
    onOpenTranslate: () -> Unit = {},
    quickOverlayRequest: Int = 0,
    onConsumeQuickOverlayRequest: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = rememberAppContainer()
    val scope = rememberCoroutineScope()

    val serviceState by ServiceStateHolder.state.collectAsStateWithLifecycle()
    val settings by app.settingsRepository.uiSettings.collectAsStateWithLifecycle()

    // Model / native availability is re-checked whenever the screen is resumed, which
    // covers returning from the model manager tab.
    var checkKey by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { checkKey++ }
    val models by app.modelManager.state.collectAsStateWithLifecycle()
    val runtime by app.modelManager.nativeStatus.collectAsStateWithLifecycle()
    val modelInstalled = app.modelManager.specFor(settings.asrModel).id in models.installedIds
    val nativeAvailable = runtime?.asr == true
    val smartTurnInstalled = ModelManager.ID_SMART_TURN_V3_2 in models.installedIds
    val smartTurnRuntimeAvailable = runtime?.smartTurn == true

    var hint by remember { mutableStateOf<String?>(null) }
    var pendingSource by remember { mutableStateOf<AudioSourceType?>(null) }
    var pendingAutoShowOverlay by remember { mutableStateOf(false) }
    var startAfterOverlayGrant by remember { mutableStateOf(false) }

    val imported by AudioImportService.state.collectAsStateWithLifecycle()
    var fileSelected by rememberSaveable { mutableStateOf(false) }
    val fileMode = (fileSelected || imported != null) && serviceState.audioSource == null
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null && serviceState.audioSource == null) {
            hint = null
            runCatching { AudioImportService.start(context, uri) }
                .onFailure { hint = "无法启动录音导入" }
        }
    }
    val isActive = serviceState.audioSource != null || imported != null
    val isRunning = serviceState.isRunning
    val isInitializing = serviceState.isInitializing
    val isStopping = serviceState.isStopping

    // Collapse the config card automatically while recording so captions own the viewport.
    var configExpanded by remember { mutableStateOf(!isActive) }
    LaunchedEffect(isActive) {
        configExpanded = !isActive
    }

    // MediaProjection consent result -> start playback capture.
    val projectionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            CaptionForegroundService.startPlaybackCapture(
                context,
                result.resultCode,
                data,
                pendingAutoShowOverlay,
            )
            hint = null
        } else {
            hint = context.getString(R.string.error_missing_projection_permission)
        }
    }

    val startForSource: (AudioSourceType, Boolean) -> Unit = { source, autoShowOverlay ->
        pendingAutoShowOverlay = autoShowOverlay
        if (source == AudioSourceType.PLAYBACK_CAPTURE) {
            val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE)
                as? MediaProjectionManager
            if (manager == null) {
                hint = "无法获取屏幕录制服务"
            } else {
                hint = null
                projectionLauncher.launch(manager.createScreenCaptureIntent())
            }
        } else {
            hint = null
            CaptionForegroundService.startMicrophone(context, autoShowOverlay)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val source = pendingSource
        pendingSource = null
        val granted = grants[Manifest.permission.RECORD_AUDIO]
            ?: hasPermission(context, Manifest.permission.RECORD_AUDIO)
        if (source != null && granted) {
            startForSource(source, pendingAutoShowOverlay)
        } else {
            hint = context.getString(R.string.error_missing_audio_permission)
        }
    }

    fun startCapture(autoShowOverlay: Boolean = false) {
        pendingAutoShowOverlay = autoShowOverlay
        val source = settings.audioSource
        val missing = requiredRuntimePermissions().filterNot { hasPermission(context, it) }
        if (missing.isNotEmpty()) {
            pendingSource = source
            permissionLauncher.launch(missing.toTypedArray())
        } else {
            startForSource(source, autoShowOverlay)
        }
    }

    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        if (Settings.canDrawOverlays(context)) {
            hint = null
            if (startAfterOverlayGrant) {
                startAfterOverlayGrant = false
                startCapture(autoShowOverlay = true)
            } else if (isActive) {
                CaptionForegroundService.toggleOverlay(context)
            }
        } else {
            startAfterOverlayGrant = false
            hint = "未授予悬浮窗权限，字幕只在应用内显示"
        }
    }

    fun toggleOverlay() {
        if (!Settings.canDrawOverlays(context)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
            runCatching { overlayPermissionLauncher.launch(intent) }
                .onFailure { hint = "无法打开悬浮窗权限设置" }
        } else {
            CaptionForegroundService.toggleOverlay(context)
        }
    }

    // Launcher long-press shortcut / Quick Settings tile: start (or reveal) the overlay.
    LaunchedEffect(quickOverlayRequest) {
        if (quickOverlayRequest <= 0) return@LaunchedEffect
        onConsumeQuickOverlayRequest()
        if (imported != null) return@LaunchedEffect
        if (isActive) {
            if (!serviceState.isOverlayVisible) {
                CaptionForegroundService.toggleOverlay(context)
            }
            return@LaunchedEffect
        }
        if (Settings.canDrawOverlays(context)) {
            startCapture(autoShowOverlay = true)
        } else {
            startAfterOverlayGrant = true
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
            runCatching { overlayPermissionLauncher.launch(intent) }
                .onFailure {
                    startAfterOverlayGrant = false
                    hint = "无法打开悬浮窗权限设置"
                }
        }
    }

    // Never pass imported text to an online provider, even after a settings change.
    val localFallback = fileMode && TranslationBackendId.fromKey(settings.translationBackend).isOnline
    val translationSettings = if (localFallback) {
        settings.copy(translationBackend = AppSettings.TRANSLATION_BACKEND_MLKIT)
    } else settings
    val targetLanguage = TranslationLanguage.fromCode(settings.translationTargetLanguage)
        ?: TranslationLanguage.CHINESE
    val translationReady by produceState(
        initialValue = serviceState.translationReady,
        translationSettings.translationBackend,
        checkKey,
        settings.translationTargetLanguage,
        settings.translationSourceLanguage,
        serviceState.translationReady,
    ) {
        value = serviceState.translationReady ||
            app.translationManager.isReady(translationSettings)
    }
    val translations = remember(translationSettings, translationReady, imported != null, checkKey) {
        mutableStateMapOf<Long, TranslationResult>()
    }
    var importError by remember(translations, translationSettings, checkKey, imported != null) {
        mutableStateOf<String?>(null)
    }
    var importSource by remember(translationSettings, translationReady, imported != null, checkKey) {
        mutableStateOf<TranslationLanguage?>(null)
    }
    LaunchedEffect(translationSettings, translationReady, imported != null, checkKey) {
        if (imported == null || !translationSettings.translationEnabled || !translationReady ||
            TranslationBackendId.fromKey(translationSettings.translationBackend).isOnline
        ) return@LaunchedEffect
        var processed = 0
        AudioImportService.state.collect { status ->
            val captions = status?.captions.orEmpty()
            while (processed < captions.size) {
                ensureActive()
                val cue = captions[processed++]
                app.translationManager.translate(cue.text, translationSettings)
                    .onSuccess {
                        translations[cue.segmentId] = it
                        importSource = it.sourceLanguage
                    }
                    .onFailure { importError = it.message ?: "本地翻译失败" }
            }
        }
    }
    val displayed = imported?.captions ?: if (fileMode) emptyList() else serviceState.recentCaptions
    val latestSource = if (fileMode) {
        importSource
    } else {
        displayed.lastOrNull { it.sourceLanguage != null }?.sourceLanguage?.let { TranslationLanguage.fromCode(it) }
    }

    val enginesLoading = imported?.let { it.running && it.smartTurn == null } ?: isInitializing
    val enginesActive = imported?.let { it.running || it.smartTurn != null } ?: isActive
    val asrRuntime = if (runtime == null) RuntimeBadge("ASR 检查中") else resolveAsrRuntime(
        isActive = enginesActive,
        isInitializing = enginesLoading,
        telemetry = imported?.telemetry ?: serviceState.telemetry,
        nativeAvailable = nativeAvailable,
    )
    val smartTurnRuntime = if (runtime == null) RuntimeBadge("断句 检查中") else resolveSmartTurnRuntime(
        settings = settings,
        modelInstalled = smartTurnInstalled,
        runtimeAvailable = smartTurnRuntimeAvailable,
        isActive = enginesActive,
        isInitializing = enginesLoading,
        telemetry = imported?.smartTurn ?: serviceState.smartTurnTelemetry,
    )

    val resolvedStatusMessage = serviceState.statusMessage.ifBlank {
        when {
            isStopping -> "正在识别剩余语音，请稍候…"
            isInitializing -> "正在加载模型，请稍候…"
            serviceState.isPaused -> "识别已暂停"
            isRunning -> "正在聆听实时语音"
            else -> "准备就绪"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Contextual Alerts (only visible when action/attention is needed)
        AlertsSection(
            modelInstalled = runtime == null || modelInstalled,
            nativeAvailable = runtime == null || nativeAvailable,
            lastError = serviceState.lastError,
            hint = hint,
            onOpenModels = onOpenModels,
            onDismissHint = { hint = null },
        )

        // 2. Active Session Live Monitor (waveform + telemetry, shown when recording/initializing)
        AnimatedVisibility(
            visible = isActive && imported == null,
            enter = fadeIn(tween(220)) + expandVertically(tween(220)),
            exit = fadeOut(tween(180)) + shrinkVertically(tween(180)),
        ) {
            LiveMonitorCard(
                statusMessage = resolvedStatusMessage,
                isRunning = isRunning,
                isInitializing = isInitializing,
                isStopping = isStopping,
                isPaused = serviceState.isPaused,
                audioLevel = serviceState.audioLevel,
                telemetry = serviceState.telemetry,
                smartTurnTelemetry = serviceState.smartTurnTelemetry,
                diagnostics = serviceState.diagnostics,
                asrRuntime = asrRuntime,
                smartTurnRuntime = smartTurnRuntime,
            )
        }

        if (fileMode) {
            Text(
                text = listOfNotNull(
                    imported?.stage ?: "选择手机中的录音，在本机解析并保存到历史记录",
                    when (imported?.smartTurn?.status) {
                        SmartTurnStatus.DISABLED -> "语义断句已关闭，按停顿断句"
                        SmartTurnStatus.MODEL_MISSING -> "缺少 Smart Turn 模型，按停顿断句"
                        SmartTurnStatus.SILERO_MISSING -> "Silero VAD 不可用，按音量断句"
                        SmartTurnStatus.RUNTIME_MISSING, SmartTurnStatus.FALLBACK -> "Smart Turn 不可用，按停顿断句"
                        else -> null
                    },
                    if (localFallback && settings.translationEnabled) "仅使用本地 ML Kit 翻译" else null,
                    if (settings.translationEnabled && !translationReady) "请先配置本地翻译引擎" else importError,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        // 3. Sleek Collapsible Engine & Translation Configuration Card
        QuickConfigCard(
            expanded = configExpanded,
            onToggleExpand = { configExpanded = !configExpanded },
            asrModel = settings.asrModel,
            language = settings.language,
            asrControlsEnabled = !isActive && !isStopping,
            asrRuntime = asrRuntime,
            smartTurnRuntime = smartTurnRuntime,
            translationEnabled = settings.translationEnabled,
            translationReady = translationReady,
            targetLanguage = targetLanguage,
            sourceLabel = latestSource?.displayName,
            localOnly = fileMode,
            translationBackend = TranslationBackendId.fromKey(translationSettings.translationBackend),
            translationError = if (fileMode) importError else serviceState.translationError,
            onModelChange = { model ->
                scope.launch { app.settingsRepository.updateAsrModel(model) }
            },
            onLanguageChange = { language ->
                scope.launch { app.settingsRepository.updateLanguage(language) }
            },
            onTranslationEnabledChange = { enabled ->
                scope.launch { app.settingsRepository.updateTranslationEnabled(enabled) }
            },
            onTargetLanguageChange = { language ->
                scope.launch {
                    app.settingsRepository.updateTranslationTargetLanguage(language.code)
                }
            },
            onBackendChange = { backend ->
                scope.launch {
                    app.settingsRepository.updateTranslationBackend(backend.key)
                }
            },
            onOpenTranslate = onOpenTranslate,
        )

        // 4. Spacious Live Caption Stage (Hero centerpiece)
        CaptionStage(
            captions = displayed,
            translations = translations,
            isActive = imported?.running ?: isActive,
            isRunning = isRunning,
            isInitializing = imported?.running ?: isInitializing,
            isStopping = isStopping,
            isPaused = serviceState.isPaused,
            translationEnabled = settings.translationEnabled,
            translationReady = translationReady && importError == null,
            emptyTitle = when {
                imported?.running == true -> "正在解析录音"
                imported != null -> "未能完成导入"
                fileMode -> "本地录音转字幕"
                isStopping -> "正在收尾保存"
                isInitializing -> "正在加载识别模型"
                serviceState.isPaused -> "字幕已暂停"
                isRunning -> "正在聆听…"
                else -> "准备开始实时字幕"
            },
            emptyHint = when {
                imported?.running == true -> "识别出的语句会依次显示在这里"
                imported != null -> "返回后可重新选择录音"
                fileMode -> "支持手机可解码的 M4A、MP3、WAV 等音频"
                isStopping -> "正在识别最后一段缓存语音，请稍候…"
                isInitializing -> "本地模型加载完成后将自动开始识别"
                serviceState.isPaused -> "点击下方「继续」按钮恢复实时识别"
                isRunning -> "语音内容将实时显示在这里"
                else -> "选择音源后点击下方按钮，离线实时转写语音"
            },
            modifier = Modifier.weight(1f),
        )

        // 5. Thumb-Zone Control Dock (Audio Source + Primary Controls)
        val task = imported
        if (task != null) {
            Button(
                onClick = {
                    if (task.running) AudioImportService.cancel(context) else AudioImportService.dismiss()
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(if (task.running) "取消导入" else "返回音源选择")
            }
        } else {
            ControlDock(
                audioSource = if (fileMode) AudioSourceType.LOCAL_FILE else settings.audioSource,
                isActive = isActive,
                isRunning = isRunning,
                isInitializing = isInitializing,
                isStopping = isStopping,
                isPaused = serviceState.isPaused,
                isOverlayVisible = serviceState.isOverlayVisible,
                onSelectSource = { source ->
                    fileSelected = source == AudioSourceType.LOCAL_FILE
                    if (!fileSelected) scope.launch { app.settingsRepository.updateAudioSource(source) }
                },
                onStart = {
                    when {
                        runtime == null -> hint = "正在检查识别引擎，请稍候"
                        !fileMode -> startCapture()
                        !modelInstalled || !nativeAvailable -> onOpenModels()
                        else -> runCatching {
                            picker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "audio/*"
                                putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                            })
                        }.onFailure { hint = "无法打开文件选择器" }
                    }
                },
                onStop = { CaptionForegroundService.stop(context, promptSaveDialog = true) },
                onTogglePause = { CaptionForegroundService.togglePause(context) },
                onToggleOverlay = { toggleOverlay() },
            )
        }
    }

    serviceState.completedSession?.let { prompt ->
        SaveSessionDialog(
            prompt = prompt,
            onSave = { title ->
                val finalTitle = title.trim().ifBlank { prompt.defaultTitle }
                scope.launch {
                    app.transcriptionRepository.renameSession(prompt.sessionId, finalTitle)
                    ServiceStateHolder.dismissCompletedPrompt()
                    hint = "已保存录音档案：$finalTitle"
                }
            },
            onDismiss = {
                ServiceStateHolder.dismissCompletedPrompt()
            },
        )
    }
}

// region Upstream state helpers

private data class RuntimeBadge(
    val label: String,
    val isError: Boolean = false,
    val isNpuActive: Boolean = false,
)

private fun resolveAsrRuntime(
    isActive: Boolean,
    isInitializing: Boolean,
    telemetry: InferenceTelemetry,
    nativeAvailable: Boolean,
): RuntimeBadge {
    if (!nativeAvailable) return RuntimeBadge("ASR 未就绪", isError = true)
    if (!isActive) return RuntimeBadge("ASR 待启动")
    if (isInitializing) return RuntimeBadge("ASR 加载中")
    return when {
        telemetry.activeProvider == AppSettings.PROVIDER_NNAPI ->
            RuntimeBadge("ASR NNAPI", isNpuActive = true)

        telemetry.fellBackFromNnapi -> RuntimeBadge("ASR CPU 回退", isError = true)
        else -> RuntimeBadge("ASR CPU")
    }
}

private fun resolveSmartTurnRuntime(
    settings: AppSettings,
    modelInstalled: Boolean,
    runtimeAvailable: Boolean,
    isActive: Boolean,
    isInitializing: Boolean,
    telemetry: SmartTurnTelemetry,
): RuntimeBadge {
    if (!isActive) {
        return when {
            !settings.semanticEndpointEnabled -> RuntimeBadge("断句 未启用")
            !modelInstalled -> RuntimeBadge("断句 缺模型", isError = true)
            !runtimeAvailable -> RuntimeBadge("断句 缺运行时", isError = true)
            else -> RuntimeBadge("断句 待启动")
        }
    }
    if (isInitializing) return RuntimeBadge("断句 加载中")
    return when (telemetry.status) {
        SmartTurnStatus.DISABLED -> RuntimeBadge("停顿断句")
        SmartTurnStatus.MODEL_MISSING -> RuntimeBadge("断句 缺模型", isError = true)
        SmartTurnStatus.RUNTIME_MISSING -> RuntimeBadge("断句 缺运行时", isError = true)
        SmartTurnStatus.SILERO_MISSING,
        SmartTurnStatus.FALLBACK,
        -> RuntimeBadge("断句 回退", isError = true)

        SmartTurnStatus.READY,
        SmartTurnStatus.RUNNING,
        -> when {
            telemetry.activeProvider == AppSettings.PROVIDER_NNAPI ->
                RuntimeBadge("断句 NNAPI（含CPU）", isNpuActive = true)

            telemetry.fellBackFromNnapi -> RuntimeBadge("断句 CPU 回退", isError = true)
            telemetry.activeProvider == null -> RuntimeBadge("断句 等待候选")
            else -> RuntimeBadge("断句 CPU")
        }
    }
}

/** Runtime permissions needed before a caption session can start. */
private fun requiredRuntimePermissions(): List<String> = buildList {
    add(Manifest.permission.RECORD_AUDIO)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(Manifest.permission.POST_NOTIFICATIONS)
    }
}

private fun hasPermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

// endregion

@Composable
private fun AlertsSection(
    modelInstalled: Boolean,
    nativeAvailable: Boolean,
    lastError: String?,
    hint: String?,
    onOpenModels: () -> Unit,
    onDismissHint: () -> Unit,
) {
    val error = lastError?.takeIf { it.isNotBlank() }
    val hasAnyAlert = !modelInstalled || !nativeAvailable || error != null || hint != null

    AnimatedVisibility(
        visible = hasAnyAlert,
        enter = fadeIn(tween(200)) + expandVertically(tween(200)),
        exit = fadeOut(tween(150)) + shrinkVertically(tween(150)),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!modelInstalled) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "当前识别模型尚未下载，请先下载模型",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onOpenModels,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "去下载",
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            if (!nativeAvailable) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "未检测到 sherpa-onnx 原生库：请将 sherpa-onnx-*.aar 放入 app/libs/ 后重新构建。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            if (error != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            if (hint != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onDismissHint),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveMonitorCard(
    statusMessage: String,
    isRunning: Boolean,
    isInitializing: Boolean,
    isStopping: Boolean,
    isPaused: Boolean,
    audioLevel: Float,
    telemetry: InferenceTelemetry,
    smartTurnTelemetry: SmartTurnTelemetry,
    diagnostics: AudioPipelineDiagnostics,
    asrRuntime: RuntimeBadge,
    smartTurnRuntime: RuntimeBadge,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HardwareBadge(
                    label = asrRuntime.label,
                    isError = asrRuntime.isError,
                    isNpuActive = asrRuntime.isNpuActive,
                )
                HardwareBadge(
                    label = smartTurnRuntime.label,
                    isError = smartTurnRuntime.isError,
                    isNpuActive = smartTurnRuntime.isNpuActive,
                )
                if (diagnostics.droppedChunks > 0L) {
                    Text(
                        text = "队列丢弃 ${diagnostics.droppedChunks} 块",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                    )
                }
            }

            if (isRunning && !isPaused && !isInitializing && !isStopping) {
                AudioWaveformMeter(level = audioLevel)
            }

            if (!isInitializing && telemetry.lastInferenceMs > 0L) {
                val audioText = if (telemetry.lastAudioMs > 0L) {
                    String.format(Locale.US, "%.1fs 音频 · ", telemetry.lastAudioMs / 1000f)
                } else {
                    ""
                }
                val rtfText = if (telemetry.lastRtf > 0f) {
                    String.format(Locale.US, " · %.2fx", telemetry.lastRtf)
                } else {
                    ""
                }
                Text(
                    text = "最近识别：${audioText}耗时 ${telemetry.lastInferenceMs} ms$rtfText",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (asrRuntime.isNpuActive) {
                        LiveActiveGreen
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            if (smartTurnTelemetry.status == SmartTurnStatus.RUNNING &&
                smartTurnTelemetry.inferenceP50Ms > 0L
            ) {
                Text(
                    text = String.format(
                        Locale.US,
                        "断句推理 p50 %d ms / p95 %d ms · 特征 p95 %d ms",
                        smartTurnTelemetry.inferenceP50Ms,
                        smartTurnTelemetry.inferenceP95Ms,
                        smartTurnTelemetry.featureP95Ms,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun HardwareBadge(
    label: String,
    isError: Boolean,
    isNpuActive: Boolean,
) {
    val bgColor = when {
        isError -> MaterialTheme.colorScheme.errorContainer
        isNpuActive -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val fgColor = when {
        isError -> MaterialTheme.colorScheme.onErrorContainer
        isNpuActive -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bgColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = if (isError) Icons.Rounded.WarningAmber else Icons.Rounded.Memory,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = fgColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun AudioWaveformMeter(level: Float) {
    val hasVoice = level > 0.04f
    val barWeights = remember { floatArrayOf(
        0.32f, 0.55f, 0.78f, 0.96f, 1.0f, 0.88f, 1.0f, 0.92f, 0.72f, 0.50f, 0.30f,
    ) }
    val amplitude by animateFloatAsState(level, tween(70), label = "audio_level")
    val activeColor = LiveActiveGreen
    val idleColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.32f)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Canvas(Modifier.size(width = 73.5.dp, height = 24.dp)) {
            val stroke = 3.5.dp.toPx()
            barWeights.forEachIndexed { index, weight ->
                val fraction = (0.18f + amplitude * weight * 0.82f).coerceIn(0.18f, 1f)
                val half = ((size.height * fraction - stroke) / 2f).coerceAtLeast(0f)
                val x = stroke * (0.5f + 2f * index)
                drawLine(
                    if (hasVoice) activeColor else idleColor,
                    Offset(x, center.y - half), Offset(x, center.y + half),
                    strokeWidth = stroke, cap = StrokeCap.Round,
                )
            }
        }
        Text(
            text = if (hasVoice) "已检测到声音信号" else "等待声音输入…",
            style = MaterialTheme.typography.labelMedium,
            color = if (hasVoice) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val recognitionLanguageOptions = listOf(
    "auto" to "自动检测",
    "zh" to "中文",
    "en" to "English",
    "ja" to "日本語",
    "ko" to "한국어",
    "yue" to "粤语",
)

@Composable
private fun QuickConfigCard(
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    asrModel: AsrModelType,
    language: String,
    asrControlsEnabled: Boolean,
    asrRuntime: RuntimeBadge,
    smartTurnRuntime: RuntimeBadge,
    translationEnabled: Boolean,
    translationReady: Boolean,
    targetLanguage: TranslationLanguage,
    sourceLabel: String?,
    localOnly: Boolean,
    translationBackend: TranslationBackendId,
    translationError: String?,
    onModelChange: (AsrModelType) -> Unit,
    onLanguageChange: (String) -> Unit,
    onTranslationEnabledChange: (Boolean) -> Unit,
    onTargetLanguageChange: (TranslationLanguage) -> Unit,
    onBackendChange: (TranslationBackendId) -> Unit,
    onOpenTranslate: () -> Unit,
) {
    val shortModelName = asrModel.displayName.substringBefore(" (")
    val languageLabel = recognitionLanguageOptions
        .firstOrNull { it.first == language }
        ?.second
        ?: language
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(220),
        label = "config_chevron",
    )

    val summaryText = buildString {
        append(shortModelName)
        append(" · ")
        append(languageLabel)
        append(" · ")
        if (translationEnabled && translationReady) {
            append("译→${targetLanguage.displayName}")
        } else if (translationEnabled) {
            append("翻译未就绪")
        } else {
            append("翻译关")
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header row (always visible, tap to expand/collapse)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                    modifier = Modifier.size(32.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = "引擎与翻译",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = summaryText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    HardwareBadge(
                        label = asrRuntime.label,
                        isError = asrRuntime.isError,
                        isNpuActive = asrRuntime.isNpuActive,
                    )
                    HardwareBadge(
                        label = smartTurnRuntime.label,
                        isError = smartTurnRuntime.isError,
                        isNpuActive = smartTurnRuntime.isNpuActive,
                    )
                }

                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (expanded) "收起配置" else "展开配置",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(chevronRotation),
                )
            }

            // Expandable body
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(200)) + expandVertically(tween(220)),
                exit = fadeOut(tween(150)) + shrinkVertically(tween(200)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    // Row 1: ASR Model + Language Hint
                    var modelMenu by remember { mutableStateOf(false) }
                    var languageMenu by remember { mutableStateOf(false) }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(modifier = Modifier.weight(1.25f)) {
                            SelectorField(
                                label = "识别模型",
                                value = shortModelName,
                                enabled = asrControlsEnabled,
                                onClick = { modelMenu = true },
                            )
                            DropdownMenu(
                                expanded = modelMenu,
                                onDismissRequest = { modelMenu = false },
                            ) {
                                AsrModelType.entries.forEach { model ->
                                    DropdownMenuItem(
                                        text = { Text(model.displayName) },
                                        onClick = {
                                            modelMenu = false
                                            onModelChange(model)
                                        },
                                    )
                                }
                            }
                        }

                        Box(modifier = Modifier.weight(0.95f)) {
                            SelectorField(
                                label = "语言提示",
                                value = languageLabel,
                                enabled = asrControlsEnabled,
                                onClick = { languageMenu = true },
                            )
                            DropdownMenu(
                                expanded = languageMenu,
                                onDismissRequest = { languageMenu = false },
                            ) {
                                recognitionLanguageOptions.forEach { (value, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label) },
                                        onClick = {
                                            languageMenu = false
                                            onLanguageChange(value)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (!asrControlsEnabled) {
                        Text(
                            text = "识别进行中，切换模型或语言将在下次开始时生效",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )

                    // Row 2: Inline Real-time Translation Controls
                    var targetMenu by remember { mutableStateOf(false) }
                    var backendMenu by remember { mutableStateOf(false) }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Translate,
                            contentDescription = null,
                            tint = if (translationEnabled && translationReady) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Text(
                                text = "实时翻译",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = when {
                                    !translationReady -> translationError ?: "未安装或未配置当前翻译引擎"
                                    sourceLabel != null -> "$sourceLabel → ${targetLanguage.displayName}"
                                    else -> "自动检测 → ${targetLanguage.displayName}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (translationReady) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (!translationReady) {
                            TextButton(
                                onClick = onOpenTranslate,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "去配置",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        Switch(
                            checked = translationEnabled,
                            onCheckedChange = { checked ->
                                if (checked && !translationReady) {
                                    onOpenTranslate()
                                } else {
                                    onTranslationEnabledChange(checked)
                                }
                            },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            SelectorField(
                                label = "目标语言",
                                value = targetLanguage.displayName,
                                enabled = true,
                                onClick = { targetMenu = true },
                            )
                            DropdownMenu(
                                expanded = targetMenu,
                                onDismissRequest = { targetMenu = false },
                            ) {
                                TranslationLanguage.targets.forEach { lang ->
                                    DropdownMenuItem(
                                        text = { Text(lang.displayName) },
                                        onClick = {
                                            targetMenu = false
                                            onTargetLanguageChange(lang)
                                        },
                                    )
                                }
                            }
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            SelectorField(
                                label = "翻译引擎",
                                value = translationBackend.label,
                                enabled = true,
                                onClick = { backendMenu = true },
                            )
                            DropdownMenu(
                                expanded = backendMenu,
                                onDismissRequest = { backendMenu = false },
                            ) {
                                TranslationBackendId.entries.filterNot { localOnly && it.isOnline }.forEach { item ->
                                    DropdownMenuItem(
                                        text = { Text(item.label) },
                                        onClick = {
                                            backendMenu = false
                                            onBackendChange(item)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    translationError?.takeIf { translationReady && it.isNotBlank() }?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectorField(
    label: String,
    value: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .alpha(if (enabled) 1f else 0.52f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun CaptionStage(
    captions: List<LiveCaption>,
    translations: Map<Long, TranslationResult>,
    isActive: Boolean,
    isRunning: Boolean,
    isInitializing: Boolean,
    isStopping: Boolean,
    isPaused: Boolean,
    translationEnabled: Boolean,
    translationReady: Boolean,
    emptyTitle: String,
    emptyHint: String,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()

    val dragging by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(captions.lastOrNull()?.segmentId) {
        if (captions.isEmpty() || dragging || listState.isScrollInProgress) return@LaunchedEffect
        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
        if (lastVisible == null || lastVisible >= captions.lastIndex - 1) {
            listState.scrollToItem(captions.lastIndex)
        }
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        if (captions.isEmpty()) {
            EmptyCaptionState(
                title = emptyTitle,
                hint = emptyHint,
                isListening = isRunning && !isPaused && !isInitializing && !isStopping,
                isLoading = isInitializing || isStopping,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(
                    items = captions,
                    key = { _, item -> item.segmentId },
                ) { index, caption ->
                    val translation = translations[caption.segmentId]
                    LiveCaptionCard(
                        caption = if (translation == null) caption else caption.copy(
                            translatedText = translation.text, sourceLanguage = translation.sourceLanguage.code,
                        ),
                        isLatest = isActive && index == captions.lastIndex,
                        translationEnabled = translationEnabled,
                        translationReady = translationReady,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyCaptionState(
    title: String,
    hint: String,
    isListening: Boolean,
    isLoading: Boolean,
) {
    val haloScale = if (isListening) rememberInfiniteTransition(label = "empty_halo").animateFloat(
        initialValue = 1f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "halo_scale",
    ) else null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier.size(80.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .graphicsLayer {
                            scaleX = haloScale?.value ?: 1f
                            scaleY = scaleX
                        }
                        .clip(CircleShape)
                        .background(
                            if (isListening) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                            } else {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                            },
                        ),
                )
                Surface(
                    modifier = Modifier.size(52.dp),
                    shape = CircleShape,
                    color = if (isListening) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            Icon(
                                imageVector = if (isListening) {
                                    Icons.Rounded.GraphicEq
                                } else {
                                    Icons.Rounded.Subtitles
                                },
                                contentDescription = null,
                                tint = if (isListening) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                },
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 19.sp,
                )
            }
        }
    }
}

@Composable
private fun LiveCaptionCard(
    caption: LiveCaption,
    isLatest: Boolean,
    translationEnabled: Boolean,
    translationReady: Boolean,
) {
    val speaker = caption.speakerLabel?.takeIf { it.isNotBlank() }
    val accentColor = when {
        speaker != null -> SpeakerPalette.colorFor(speaker)
        isLatest -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = if (isLatest) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        tonalElevation = 2.dp,
        border = if (isLatest) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
        } else {
            null
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Subtle speaker / latest accent indicator bar
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(accentColor),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = caption.timestamp,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (speaker != null) {
                        SpeakerBadge(speaker)
                    }
                    if (isLatest) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = "最新",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                val translated = caption.translatedText?.takeIf { it.isNotBlank() }
                if (translated != null) {
                    Text(
                        text = translated,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isLatest) FontWeight.Medium else FontWeight.Normal,
                        lineHeight = 24.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val sourceLabel = TranslationLanguage.fromCode(caption.sourceLanguage)
                        ?.displayName ?: "原文"
                    Text(
                        text = "$sourceLabel · ${caption.text}",
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = caption.text,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isLatest) FontWeight.Medium else FontWeight.Normal,
                        lineHeight = 24.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (translationEnabled && translationReady) {
                        Text(
                            text = "正在翻译…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlDock(
    audioSource: AudioSourceType,
    isActive: Boolean,
    isRunning: Boolean,
    isInitializing: Boolean,
    isStopping: Boolean,
    isPaused: Boolean,
    isOverlayVisible: Boolean,
    onSelectSource: (AudioSourceType) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onTogglePause: () -> Unit,
    onToggleOverlay: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Hide source switcher while active so the thumb dock stays clean and focused.
        AnimatedVisibility(
            visible = !isActive,
            enter = fadeIn(tween(180)) + expandVertically(tween(200)),
            exit = fadeOut(tween(150)) + shrinkVertically(tween(180)),
        ) {
            SourceSelector(
                selected = audioSource,
                enabled = !isActive && !isStopping,
                onSelect = onSelectSource,
            )
        }

        AnimatedContent(
            targetState = isActive,
            transitionSpec = {
                fadeIn(tween(200)) togetherWith fadeOut(tween(160))
            },
            label = "control_dock_buttons",
        ) { active ->
            if (!active) {
                Button(
                    onClick = onStart,
                    enabled = !isStopping,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (audioSource == AudioSourceType.LOCAL_FILE) "选择录音并解析" else "开始实时字幕",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = onStop,
                        enabled = !isStopping,
                        modifier = Modifier
                            .weight(1.2f)
                            .height(50.dp),
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) {
                        if (isStopping || isInitializing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onError,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = when {
                                isStopping -> "正在保存…"
                                isInitializing -> "取消加载"
                                else -> "停止"
                            },
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }

                    FilledTonalButton(
                        onClick = onTogglePause,
                        enabled = isRunning && !isInitializing && !isStopping,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (isPaused) "继续" else "暂停",
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }

                    FilledTonalButton(
                        onClick = onToggleOverlay,
                        enabled = isActive && !isStopping,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        colors = if (isOverlayVisible) {
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        } else {
                            ButtonDefaults.filledTonalButtonColors()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Layers,
                            contentDescription = "悬浮字幕",
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (isOverlayVisible) "浮窗开" else "浮窗",
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourceSelector(
    selected: AudioSourceType,
    enabled: Boolean,
    onSelect: (AudioSourceType) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = listOf(
        AudioSourceType.PLAYBACK_CAPTURE to "手机内录",
        AudioSourceType.MICROPHONE to "麦克风收音",
        AudioSourceType.LOCAL_FILE to "本地导入",
    )

    SingleChoiceSegmentedButtonRow(
        modifier = modifier.fillMaxWidth(),
    ) {
        options.forEachIndexed { index, (source, label) ->
            val isSelected = selected == source
            SegmentedButton(
                selected = isSelected,
                onClick = { onSelect(source) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = options.size,
                ),
                icon = {},
                label = {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun SaveSessionDialog(
    prompt: CompletedSessionPrompt,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember(prompt.sessionId) { mutableStateOf(prompt.defaultTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "保存本次录音档案",
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "已处理全部缓存语音，共识别 ${prompt.segmentCount} 段字幕 · 时长 ${formatDuration(prompt.durationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("档案名称") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title) },
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("保留默认名")
            }
        },
    )
}
