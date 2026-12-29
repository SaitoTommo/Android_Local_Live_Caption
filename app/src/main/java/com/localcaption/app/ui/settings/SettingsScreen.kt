@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.localcaption.app.ui.settings

import androidx.compose.foundation.layout.FlowRow

import com.localcaption.app.R
import com.localcaption.app.localText
import androidx.compose.ui.res.stringResource

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localcaption.app.asr.ModelManager
import com.localcaption.app.data.model.AsrModelType
import com.localcaption.app.data.model.AudioSourceType
import com.localcaption.app.data.prefs.AppSettings
import com.localcaption.app.data.prefs.EndpointTiming
import com.localcaption.app.ui.common.rememberAppContainer
import java.util.Locale
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Languages offered as an ASR hint (`auto` lets the model detect it). */
private val languageOptions get() = listOf(
    "auto" to localText(R.string.history_auto),
    "zh" to localText(R.string.lang_chinese),
    "en" to "English",
    "ja" to localText(R.string.live_japanese),
    "ko" to localText(R.string.language_korean),
    "yue" to localText(R.string.live_cantonese),
)

/** All user facing preferences, persisted immediately (sliders on release). */
@Composable
fun SettingsScreen(
    onOpenModels: () -> Unit = {},
    onOpenLicenses: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = rememberAppContainer()
    val scope = rememberCoroutineScope()

    val stored by app.settingsRepository.uiSettings.collectAsStateWithLifecycle()
    val modelState by app.modelManager.state.collectAsStateWithLifecycle()

    // Permission state is re-read on every resume, which covers returning from the
    // system permission/battery screens.
    var permissionKey by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { permissionKey++ }

    val overlayGranted = remember(permissionKey) { Settings.canDrawOverlays(context) }
    val batteryExempt = remember(permissionKey) {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
    }
    val runtime by app.modelManager.nativeStatus.collectAsStateWithLifecycle()
    val smartTurnInstalled = ModelManager.ID_SMART_TURN_V3_2 in modelState.installedIds
    val smartTurnRuntimeAvailable = runtime?.smartTurn == true
    val sileroInstalled = ModelManager.ID_SILERO_VAD in modelState.installedIds

    fun openOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
        runCatching { context.startActivity(intent) }
    }

    fun openBatteryPermission() {
        val request = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}"),
        )
        val opened = runCatching { context.startActivity(request) }.isSuccess
        if (!opened) {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
    }

    fun openAppDetails() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        )
        runCatching { context.startActivity(intent) }
    }

    // Local draft so slider drags stay smooth; only committed changes hit DataStore.
    var draft by remember { mutableStateOf<AppSettings?>(null) }
    val current = draft ?: stored

    fun persist(updated: AppSettings) {
        draft = updated
        scope.launch { app.settingsRepository.update(updated) }
    }

    fun preview(updated: AppSettings) {
        draft = updated
    }

    fun commit() {
        val pending = draft ?: return
        scope.launch { app.settingsRepository.update(pending) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "title") {
            Text(
                text = stringResource(R.string.settings_settings),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        item(key = "language") {
            InterfaceLanguagePicker()
        }
        item(key = "permissions") {
            PermissionsSection(
                overlayGranted = overlayGranted,
                batteryExempt = batteryExempt,
                onRequestOverlay = { openOverlayPermission() },
                onRequestBattery = { openBatteryPermission() },
                onOpenAppDetails = { openAppDetails() },
            )
        }
        item(key = "recognition") {
            SettingsSection(localText(R.string.settings_speech_recognition)) {
                Text(
                    text = stringResource(R.string.live_speech_model),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AsrModelType.entries.forEach { model ->
                        FilterChip(
                            selected = current.asrModel == model,
                            onClick = { persist(current.copy(asrModel = model)) },
                            label = { Text(model.displayName) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.live_speech_language),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    languageOptions.forEach { (value, label) ->
                        FilterChip(
                            selected = current.language == value,
                            onClick = { persist(current.copy(language = value)) },
                            label = { Text(label) },
                        )
                    }
                }

                SliderRow(
                    title = localText(R.string.settings_inference_threads),
                    valueText = "${current.numThreads}",
                    value = current.numThreads.toFloat(),
                    valueRange = AppSettings.MIN_NUM_THREADS.toFloat()..
                        AppSettings.MAX_NUM_THREADS.toFloat(),
                    steps = AppSettings.MAX_NUM_THREADS - AppSettings.MIN_NUM_THREADS - 1,
                    onValueChange = {
                        preview(current.copy(numThreads = it.roundToInt()))
                    },
                    onValueChangeFinished = { commit() },
                    inputValue = "${current.numThreads}",
                    inputUnit = localText(R.string.settings_threads),
                    inputRangeHint = localText(R.string.settings_range, AppSettings.MIN_NUM_THREADS, AppSettings.MAX_NUM_THREADS),
                    onDirectInput = { typed ->
                        persist(
                            current.copy(
                                numThreads = typed.roundToInt().coerceIn(
                                    AppSettings.MIN_NUM_THREADS,
                                    AppSettings.MAX_NUM_THREADS,
                                ),
                            ),
                        )
                    },
                )

                Text(
                    text = stringResource(R.string.settings_hardware_acceleration),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = current.executionProvider != AppSettings.PROVIDER_NNAPI,
                        onClick = { persist(current.copy(executionProvider = AppSettings.PROVIDER_CPU)) },
                        label = { Text(stringResource(R.string.settings_cpu_stable)) },
                    )
                    FilterChip(
                        selected = current.executionProvider == AppSettings.PROVIDER_NNAPI,
                        onClick = { persist(current.copy(executionProvider = AppSettings.PROVIDER_NNAPI)) },
                        label = { Text(stringResource(R.string.settings_nnapi_beta)) },
                    )
                }
                Text(
                    text = localText(R.string.settings_nnapi_can_offload_work_to_the_npu) +
                        localText(R.string.settings_for_lower_latency_try_sensevoice_small_or),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item(key = "speaker") {
            SettingsSection(localText(R.string.settings_speaker_identification)) {
                SwitchRow(
                    title = localText(R.string.settings_identify_speakers),
                    subtitle = localText(R.string.settings_requires_3d_speaker_skipped_if_the_model),
                    checked = current.enableDiarization,
                    onCheckedChange = {
                        persist(current.copy(enableDiarization = it))
                    },
                )
                SliderRow(
                    title = localText(R.string.settings_voice_similarity_threshold),
                    valueText = String.format(Locale.US, "%.2f", current.diarizationThreshold),
                    value = current.diarizationThreshold,
                    valueRange = 0.1f..0.95f,
                    enabled = current.enableDiarization,
                    onValueChange = {
                        preview(current.copy(diarizationThreshold = it))
                    },
                    onValueChangeFinished = { commit() },
                    inputValue = String.format(Locale.US, "%.2f", current.diarizationThreshold),
                    inputUnit = "",
                    inputRangeHint = localText(R.string.settings_range_0_10_0_95),
                    isDecimal = true,
                    onDirectInput = { typed ->
                        persist(current.copy(diarizationThreshold = typed.coerceIn(0.1f, 0.95f)))
                    },
                )
            }
        }
        item(key = "endpoint") {
            SettingsSection(localText(R.string.settings_smart_segmentation)) {
                val semanticOn = current.semanticEndpointEnabled
                val semanticStatusText = when {
                    !semanticOn -> localText(R.string.settings_off_using_pauses)
                    runtime == null -> localText(R.string.settings_checking_speech_engine)
                    !smartTurnInstalled -> localText(R.string.settings_smart_turn_v3_2_missing)
                    !smartTurnRuntimeAvailable -> localText(R.string.settings_onnx_runtime_missing)
                    !sileroInstalled -> localText(R.string.settings_silero_vad_missing_using_fallback)
                    current.smartTurnNnapiEnabled -> localText(R.string.settings_on_nnapi_requested_may_use_cpu)
                    else -> localText(R.string.settings_on_cpu)
                }
                SwitchRow(
                    title = localText(R.string.settings_smart_turn),
                    subtitle = localText(R.string.settings_checks_whether_speech_is_complete_after_a, semanticStatusText),
                    checked = semanticOn,
                    onCheckedChange = { enabled ->
                        persist(current.copy(semanticEndpointEnabled = enabled))
                    },
                )
                if (semanticOn && runtime != null && (!smartTurnInstalled || !smartTurnRuntimeAvailable || !sileroInstalled)) {
                    TextButton(
                        onClick = onOpenModels,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            horizontal = 0.dp,
                            vertical = 0.dp,
                        ),
                    ) {
                        Text(
                            text = when {
                                !smartTurnInstalled -> localText(R.string.settings_get_smart_turn_in_models)
                                !sileroInstalled -> localText(R.string.settings_get_silero_vad_in_models)
                                else -> localText(R.string.settings_check_models_and_runtime)
                            },
                        )
                    }
                }
                SwitchRow(
                    title = localText(R.string.settings_npu_acceleration_nnapi),
                    subtitle = if (semanticOn) {
                        localText(R.string.settings_only_affects_smart_turn_independent_of_speech)
                    } else {
                        localText(R.string.settings_enable_smart_turn_first_only_affects_segmentation)
                    },
                    checked = current.smartTurnNnapiEnabled,
                    enabled = semanticOn,
                    onCheckedChange = { enabled ->
                        persist(current.copy(smartTurnNnapiEnabled = enabled))
                    },
                )
                Text(
                    text = stringResource(R.string.settings_changes_to_these_settings_and_models_apply),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                var advancedExpanded by rememberSaveable { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { advancedExpanded = !advancedExpanded }
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.settings_advanced),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = if (advancedExpanded) {
                            Icons.Filled.ExpandLess
                        } else {
                            Icons.Filled.ExpandMore
                        },
                        contentDescription = if (advancedExpanded) localText(R.string.settings_collapse_advanced_settings) else localText(R.string.settings_expand_advanced_settings),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                if (advancedExpanded) {
                    val timing = current.endpointTiming
                    Text(
                        text = stringResource(R.string.settings_device_audio_microphone_and_imports_share_these),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    fun changeTiming(next: EndpointTiming, save: Boolean) {
                        val updated = current.copy(endpointTiming = next.sanitized())
                        if (save) persist(updated) else preview(updated)
                    }
                    TimingSlider(
                        title = localText(R.string.settings_minimum_pause), value = timing.candidateMs,
                        range = EndpointTiming.CANDIDATE_RANGE,
                        hint = localText(R.string.settings_check_for_a_complete_sentence_after_this),
                        onCommit = { commit() },
                    ) { ms, save -> changeTiming(timing.copy(candidateMs = ms), save) }
                    TimingSlider(
                        title = localText(R.string.settings_silence_timeout), value = timing.timeoutMs,
                        range = maxOf(timing.candidateMs, EndpointTiming.MIN_TIMEOUT)..EndpointTiming.MAX_TIMEOUT,
                        hint = localText(R.string.settings_end_a_caption_after_this_much_silence),
                        onCommit = { commit() },
                    ) { ms, save -> changeTiming(timing.copy(timeoutMs = ms), save) }
                    TimingSlider(
                        title = localText(R.string.settings_max_caption_length), value = timing.maxCueMs / 1000,
                        range = EndpointTiming.CUE_RANGE.first / 1000..EndpointTiming.CUE_RANGE.last / 1000,
                        unit = localText(R.string.settings_s), hint = localText(R.string.settings_limit_caption_duration_during_continuous_speech_short),
                        onCommit = { commit() },
                    ) { seconds, save -> changeTiming(timing.copy(maxCueMs = seconds * 1000), save) }
                    TextButton(
                        onClick = { changeTiming(EndpointTiming(), true) },
                        enabled = timing != EndpointTiming(),
                    ) { Text(localText(R.string.settings_reset_timing_defaults)) }
                    SliderRow(
                        title = localText(R.string.settings_voice_detection_threshold),
                        valueText = String.format(Locale.US, "%.2f", current.vadThreshold),
                        value = current.vadThreshold,
                        valueRange = 0.20f..0.90f,
                        onValueChange = {
                            preview(current.copy(vadThreshold = it))
                        },
                        onValueChangeFinished = { commit() },
                        inputValue = String.format(Locale.US, "%.2f", current.vadThreshold),
                        inputUnit = "",
                        inputRangeHint = localText(R.string.settings_range_0_20_0_90_try_0),
                        isDecimal = true,
                        onDirectInput = { typed ->
                            persist(current.copy(vadThreshold = typed.coerceIn(0.20f, 0.90f)))
                        },
                    )
                    Text(
                        text = stringResource(R.string.settings_if_background_music_delays_captions_try_raising),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item(key = "overlay") {
            SettingsSection(localText(R.string.live_floating_captions)) {
                SliderRow(
                    title = localText(R.string.settings_font_size),
                    valueText = String.format(Locale.US, "%.0f sp", current.fontSizeSp),
                    value = current.fontSizeSp,
                    valueRange = 12f..40f,
                    onValueChange = { preview(current.copy(fontSizeSp = it)) },
                    onValueChangeFinished = { commit() },
                    inputValue = String.format(Locale.US, "%.0f", current.fontSizeSp),
                    inputUnit = "sp",
                    inputRangeHint = localText(R.string.settings_range_12_40_sp),
                    onDirectInput = { typed ->
                        persist(current.copy(fontSizeSp = typed.coerceIn(12f, 40f)))
                    },
                )
                SliderRow(
                    title = localText(R.string.settings_background_opacity),
                    valueText = "${(current.overlayBgAlpha * 100).roundToInt()}%",
                    value = current.overlayBgAlpha,
                    valueRange = AppSettings.MIN_OVERLAY_ALPHA..AppSettings.MAX_OVERLAY_ALPHA,
                    onValueChange = { preview(current.copy(overlayBgAlpha = it)) },
                    onValueChangeFinished = { commit() },
                    inputValue = "${(current.overlayBgAlpha * 100).roundToInt()}",
                    inputUnit = "%",
                    inputRangeHint = localText(R.string.settings_range_10_100),
                    onDirectInput = { typed ->
                        persist(
                            current.copy(
                                overlayBgAlpha = (typed / 100f).coerceIn(
                                    AppSettings.MIN_OVERLAY_ALPHA,
                                    AppSettings.MAX_OVERLAY_ALPHA,
                                ),
                            ),
                        )
                    },
                )
                SliderRow(
                    title = localText(R.string.settings_maximum_lines),
                    valueText = localText(R.string.settings_lines, current.overlayMaxLines),
                    value = current.overlayMaxLines.toFloat(),
                    valueRange = AppSettings.MIN_OVERLAY_LINES.toFloat()..
                        AppSettings.MAX_OVERLAY_LINES.toFloat(),
                    steps = AppSettings.MAX_OVERLAY_LINES - AppSettings.MIN_OVERLAY_LINES - 1,
                    onValueChange = {
                        preview(current.copy(overlayMaxLines = it.roundToInt()))
                    },
                    onValueChangeFinished = { commit() },
                    inputValue = "${current.overlayMaxLines}",
                    inputUnit = localText(R.string.settings_lines_509),
                    inputRangeHint = localText(R.string.settings_range_lines, AppSettings.MIN_OVERLAY_LINES, AppSettings.MAX_OVERLAY_LINES),
                    onDirectInput = { typed ->
                        persist(
                            current.copy(
                                overlayMaxLines = typed.roundToInt().coerceIn(
                                    AppSettings.MIN_OVERLAY_LINES,
                                    AppSettings.MAX_OVERLAY_LINES,
                                ),
                            ),
                        )
                    },
                )
                SwitchRow(
                    title = localText(R.string.settings_show_timestamps),
                    subtitle = localText(R.string.settings_show_the_start_time_of_each_floating),
                    checked = current.showTimestamps,
                    onCheckedChange = { persist(current.copy(showTimestamps = it)) },
                )
            }
        }
        item(key = "export") {
            SettingsSection(localText(R.string.settings_export)) {
                SwitchRow(
                    title = localText(R.string.settings_include_speakers),
                    checked = current.exportIncludeSpeaker,
                    onCheckedChange = { persist(current.copy(exportIncludeSpeaker = it)) },
                )
                SwitchRow(
                    title = localText(R.string.settings_include_timestamps),
                    subtitle = localText(R.string.settings_only_affects_txt_srt_always_includes_timing),
                    checked = current.exportIncludeTimestamps,
                    onCheckedChange = { persist(current.copy(exportIncludeTimestamps = it)) },
                )
            }
        }
        item(key = "about") {
            SettingsSection(localText(R.string.settings_about)) {
                val versionName = remember(context) {
                    @Suppress("DEPRECATION")
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                }
                versionName?.let { Text(localText(R.string.settings_version, it), style = MaterialTheme.typography.bodyMedium) }
                OutlinedButton(
                    onClick = onOpenLicenses,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.license_open_source_licenses))
                }
                Text(
                    text = localText(R.string.settings_view_models_runtimes_libraries_project_links_and) +
                        localText(R.string.settings_proprietary_services_such_as_ml_kit_are),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun InterfaceLanguagePicker() {
    val activity = LocalContext.current
    val language = com.localcaption.app.AppLanguage
    var selected by remember { mutableStateOf(language.selected(activity)) }
    val options = listOf("" to stringResource(R.string.language_system)) +
        language.supported(activity).map { tag ->
            val locale = java.util.Locale.forLanguageTag(tag)
            tag to locale.getDisplayName(locale)
        }
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.language_title), modifier = Modifier.weight(1f))
            Text(options.first { it.first == selected }.second)
            Icon(Icons.Filled.ExpandMore, contentDescription = null)
        }
        androidx.compose.material3.DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            options.forEach { (code, label) ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        expanded = false
                        selected = code
                        language.apply(activity, code)
                    },
                )
            }
        }
    }
}

@Composable
private fun PermissionsSection(
    overlayGranted: Boolean,
    batteryExempt: Boolean,
    onRequestOverlay: () -> Unit,
    onRequestBattery: () -> Unit,
    onOpenAppDetails: () -> Unit,
) {
    SettingsSection(localText(R.string.settings_permissions_and_background_use)) {
        Text(
            text = stringResource(R.string.settings_floating_captions_need_permission_to_appear_over),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        PermissionStatus(
            title = localText(R.string.settings_display_over_other_apps),
            granted = overlayGranted,
            grantedHint = localText(R.string.settings_captions_can_appear_over_other_apps),
            deniedHint = localText(R.string.settings_without_permission_captions_appear_only_inside_this),
        )
        OutlinedButton(onClick = onRequestOverlay, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.settings_grant_permission))
        }

        PermissionStatus(
            title = localText(R.string.settings_background_access),
            granted = batteryExempt,
            grantedHint = localText(R.string.settings_battery_optimization_is_off_transcription_can_continue),
            deniedHint = localText(R.string.settings_battery_optimization_may_stop_transcription_when_you),
        )
        OutlinedButton(onClick = onRequestBattery, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.settings_allow_background_use))
        }
        OutlinedButton(onClick = onOpenAppDetails, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.settings_app_info_and_auto_start))
        }
        Text(
            text = localText(R.string.settings_on_miui_hyperos_emui_coloros_or_originos) +
                localText(R.string.settings_allow_background_activity_in_app_info_battery) +
                localText(R.string.settings_to_keep_floating_captions_running_when_the),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PermissionStatus(
    title: String,
    granted: Boolean,
    grantedHint: String,
    deniedHint: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = if (granted) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.error
            },
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = if (granted) grantedHint else deniedHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = if (granted) localText(R.string.settings_on) else localText(R.string.settings_off),
            style = MaterialTheme.typography.labelMedium,
            color = if (granted) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.error
            },
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp),
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.55f)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun TimingSlider(
    title: String,
    value: Int,
    range: IntRange,
    unit: String = localText(R.string.settings_ms),
    hint: String,
    onCommit: () -> Unit,
    onChange: (Int, Boolean) -> Unit,
) {
    SliderRow(
        title = title,
        valueText = "$value $unit",
        value = value.toFloat(),
        valueRange = range.first.toFloat()..range.last.toFloat(),
        onValueChange = { onChange(it.roundToInt().coerceIn(range), false) },
        onValueChangeFinished = onCommit,
        inputValue = value.toString(),
        inputUnit = unit,
        inputRangeHint = "${range.first}–${range.last} $unit。$hint",
        onDirectInput = { if (it.isFinite()) onChange(it.roundToInt().coerceIn(range), true) },
    )
}

@Composable
private fun SliderRow(
    title: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    steps: Int = 0,
    enabled: Boolean = true,
    inputValue: String = "",
    inputUnit: String = "",
    inputRangeHint: String = "",
    isDecimal: Boolean = false,
    onDirectInput: ((Float) -> Unit)? = null,
) {
    var showInputDialog by remember { mutableStateOf(false) }
    var draftText by remember { mutableStateOf("") }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            if (onDirectInput != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.clickable(enabled = enabled) {
                        draftText = inputValue
                        showInputDialog = true
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = valueText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = localText(R.string.settings_enter_a_value),
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            } else {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            enabled = enabled,
            onValueChangeFinished = onValueChangeFinished,
        )
    }

    if (showInputDialog && onDirectInput != null) {
        AlertDialog(
            onDismissRequest = { showInputDialog = false },
            title = { Text(stringResource(R.string.settings_set, title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (inputRangeHint.isNotBlank()) {
                        Text(
                            text = inputRangeHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = { draftText = it },
                        singleLine = true,
                        label = {
                            Text(if (inputUnit.isNotBlank()) localText(R.string.settings_value, inputUnit) else localText(R.string.settings_value_541))
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (isDecimal) KeyboardType.Decimal else KeyboardType.Number,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsed = draftText.trim().toFloatOrNull()
                        showInputDialog = false
                        if (parsed != null) {
                            onDirectInput(parsed)
                        }
                    },
                ) {
                    Text(stringResource(R.string.history_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showInputDialog = false }) { Text(localText(R.string.service_cancel)) }
            },
        )
    }
}
