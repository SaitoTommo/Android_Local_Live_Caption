package com.localcaption.app.ui.settings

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
private val languageOptions = listOf(
    "auto" to "自动",
    "zh" to "中文",
    "en" to "English",
    "ja" to "日本語",
    "ko" to "한국어",
    "yue" to "粤语",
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
                text = "设置",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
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
            SettingsSection("语音识别") {
                Text(
                    text = "识别模型",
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
                    text = "语言提示",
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
                    title = "推理线程数",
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
                    inputUnit = "线程",
                    inputRangeHint = "范围：${AppSettings.MIN_NUM_THREADS} – ${AppSettings.MAX_NUM_THREADS}",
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
                    text = "推理后端（硬件加速）",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = current.executionProvider != AppSettings.PROVIDER_NNAPI,
                        onClick = { persist(current.copy(executionProvider = AppSettings.PROVIDER_CPU)) },
                        label = { Text("CPU（稳定推荐）") },
                    )
                    FilterChip(
                        selected = current.executionProvider == AppSettings.PROVIDER_NNAPI,
                        onClick = { persist(current.copy(executionProvider = AppSettings.PROVIDER_NNAPI)) },
                        label = { Text("NNAPI（实验性 NPU）") },
                    )
                }
                Text(
                    text = "提示：NNAPI 会尝试将部分算子委托给手机 NPU/DSP；若当前模型不支持会自动安全回退到 CPU。" +
                        "想要更低延迟，推荐优先切换至 SenseVoice Small 或 Paraformer-zh Small，并将推理线程调至 4。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item(key = "speaker") {
            SettingsSection("说话人分离") {
                SwitchRow(
                    title = "启用说话人分离",
                    subtitle = "需要 3D-Speaker 嵌入模型，未安装时自动跳过",
                    checked = current.enableDiarization,
                    onCheckedChange = {
                        persist(current.copy(enableDiarization = it))
                    },
                )
                SliderRow(
                    title = "聚类相似度阈值",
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
                    inputRangeHint = "范围：0.10 – 0.95",
                    isDecimal = true,
                    onDirectInput = { typed ->
                        persist(current.copy(diarizationThreshold = typed.coerceIn(0.1f, 0.95f)))
                    },
                )
            }
        }
        item(key = "endpoint") {
            SettingsSection("智能断句") {
                val semanticOn = current.semanticEndpointEnabled
                val semanticStatusText = when {
                    !semanticOn -> "已关闭，使用 Silero 静音断句"
                    runtime == null -> "正在检查识别引擎"
                    !smartTurnInstalled -> "缺少 Smart Turn v3.2 模型"
                    !smartTurnRuntimeAvailable -> "缺少 ONNX Runtime 运行时"
                    !sileroInstalled -> "缺少 Silero VAD，语义断句将回退"
                    current.smartTurnNnapiEnabled -> "已启用 · 请求 NNAPI 会话（可能含 CPU 算子）"
                    else -> "已启用 · CPU"
                }
                SwitchRow(
                    title = "语义断句（Smart Turn）",
                    subtitle = "$semanticStatusText。模型、运行时与 Silero 均可用时生效；在停顿后确认是否真正说完。",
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
                                !smartTurnInstalled -> "去识别引擎页下载 Smart Turn 模型"
                                !sileroInstalled -> "去识别引擎页安装 Silero VAD"
                                else -> "查看模型与运行时状态"
                            },
                        )
                    }
                }
                SwitchRow(
                    title = "NPU 加速（NNAPI）",
                    subtitle = if (semanticOn) {
                        "仅加速 Smart Turn，与识别模型的 NNAPI 开关独立；默认关闭，初始化或运行失败会自动回退 CPU。"
                    } else {
                        "开启语义断句后可选择；仅影响 Smart Turn，失败自动回退 CPU。"
                    },
                    checked = current.smartTurnNnapiEnabled,
                    enabled = semanticOn,
                    onCheckedChange = { enabled ->
                        persist(current.copy(smartTurnNnapiEnabled = enabled))
                    },
                )
                Text(
                    text = "设置与模型变更会在下一次开始字幕会话时生效，当前会话不会中途切换。",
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
                        text = "高级设置",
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
                        contentDescription = if (advancedExpanded) "收起高级设置" else "展开高级设置",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                if (advancedExpanded) {
                    val timing = current.endpointTiming
                    Text(
                        text = "手机内录、麦克风和本地导入共用以下参数。开启语义断句后，下次识别生效。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    fun changeTiming(next: EndpointTiming, save: Boolean) {
                        val updated = current.copy(endpointTiming = next.sanitized())
                        if (save) persist(updated) else preview(updated)
                    }
                    TimingSlider(
                        title = "候选断句停顿", value = timing.candidateMs,
                        range = EndpointTiming.CANDIDATE_RANGE,
                        hint = "停顿达到这个时长时，判断一句话是否说完。数值越小，越容易检测到短停顿。",
                        onCommit = { commit() },
                    ) { ms, save -> changeTiming(timing.copy(candidateMs = ms), save) }
                    TimingSlider(
                        title = "强制断句静音时间", value = timing.timeoutMs,
                        range = maxOf(timing.candidateMs, EndpointTiming.MIN_TIMEOUT)..EndpointTiming.MAX_TIMEOUT,
                        hint = "静音达到这个时长时，即使模型判断还没说完也会断句。不能短于候选停顿。",
                        onCommit = { commit() },
                    ) { ms, save -> changeTiming(timing.copy(timeoutMs = ms), save) }
                    TimingSlider(
                        title = "单段最长时间", value = timing.maxCueMs / 1000,
                        range = EndpointTiming.CUE_RANGE.first / 1000..EndpointTiming.CUE_RANGE.last / 1000,
                        unit = "秒", hint = "连续说话时每段字幕的时长上限。过短可能切开完整句子。",
                        onCommit = { commit() },
                    ) { seconds, save -> changeTiming(timing.copy(maxCueMs = seconds * 1000), save) }
                    TextButton(
                        onClick = { changeTiming(EndpointTiming(), true) },
                        enabled = timing != EndpointTiming(),
                    ) { Text("恢复这三项的默认值") }
                    SliderRow(
                        title = "人声检测阈值（抗 BGM）",
                        valueText = String.format(Locale.US, "%.2f", current.vadThreshold),
                        value = current.vadThreshold,
                        valueRange = 0.20f..0.90f,
                        onValueChange = {
                            preview(current.copy(vadThreshold = it))
                        },
                        onValueChangeFinished = { commit() },
                        inputValue = String.format(Locale.US, "%.2f", current.vadThreshold),
                        inputUnit = "",
                        inputRangeHint = "范围：0.20 – 0.90（视频有 BGM 不出字时建议调至 0.60–0.75）",
                        isDecimal = true,
                        onDirectInput = { typed ->
                            persist(current.copy(vadThreshold = typed.coerceIn(0.20f, 0.90f)))
                        },
                    )
                    Text(
                        text = "视频有持续 BGM 导致长时间不出字时，可适当调高此阈值（如 0.60–0.75）过滤音乐。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item(key = "overlay") {
            SettingsSection("悬浮字幕") {
                SliderRow(
                    title = "字号",
                    valueText = String.format(Locale.US, "%.0f sp", current.fontSizeSp),
                    value = current.fontSizeSp,
                    valueRange = 12f..40f,
                    onValueChange = { preview(current.copy(fontSizeSp = it)) },
                    onValueChangeFinished = { commit() },
                    inputValue = String.format(Locale.US, "%.0f", current.fontSizeSp),
                    inputUnit = "sp",
                    inputRangeHint = "范围：12 – 40 sp",
                    onDirectInput = { typed ->
                        persist(current.copy(fontSizeSp = typed.coerceIn(12f, 40f)))
                    },
                )
                SliderRow(
                    title = "背景不透明度",
                    valueText = "${(current.overlayBgAlpha * 100).roundToInt()}%",
                    value = current.overlayBgAlpha,
                    valueRange = AppSettings.MIN_OVERLAY_ALPHA..AppSettings.MAX_OVERLAY_ALPHA,
                    onValueChange = { preview(current.copy(overlayBgAlpha = it)) },
                    onValueChangeFinished = { commit() },
                    inputValue = "${(current.overlayBgAlpha * 100).roundToInt()}",
                    inputUnit = "%",
                    inputRangeHint = "范围：10 – 100 %",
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
                    title = "最多显示行数",
                    valueText = "${current.overlayMaxLines} 行",
                    value = current.overlayMaxLines.toFloat(),
                    valueRange = AppSettings.MIN_OVERLAY_LINES.toFloat()..
                        AppSettings.MAX_OVERLAY_LINES.toFloat(),
                    steps = AppSettings.MAX_OVERLAY_LINES - AppSettings.MIN_OVERLAY_LINES - 1,
                    onValueChange = {
                        preview(current.copy(overlayMaxLines = it.roundToInt()))
                    },
                    onValueChangeFinished = { commit() },
                    inputValue = "${current.overlayMaxLines}",
                    inputUnit = "行",
                    inputRangeHint = "范围：${AppSettings.MIN_OVERLAY_LINES} – ${AppSettings.MAX_OVERLAY_LINES} 行",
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
                    title = "显示时间戳",
                    subtitle = "在悬浮窗每条字幕前显示开始时间",
                    checked = current.showTimestamps,
                    onCheckedChange = { persist(current.copy(showTimestamps = it)) },
                )
            }
        }
        item(key = "export") {
            SettingsSection("导出") {
                SwitchRow(
                    title = "导出时包含说话人",
                    checked = current.exportIncludeSpeaker,
                    onCheckedChange = { persist(current.copy(exportIncludeSpeaker = it)) },
                )
                SwitchRow(
                    title = "导出时包含时间戳",
                    subtitle = "仅影响 TXT 导出，SRT 始终带时间轴",
                    checked = current.exportIncludeTimestamps,
                    onCheckedChange = { persist(current.copy(exportIncludeTimestamps = it)) },
                )
            }
        }
        item(key = "about") {
            SettingsSection("关于") {
                val versionName = remember(context) {
                    @Suppress("DEPRECATION")
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                }
                versionName?.let { Text("版本 $it", style = MaterialTheme.typography.bodyMedium) }
                OutlinedButton(
                    onClick = onOpenLicenses,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("开源软件与许可")
                }
                Text(
                    text = "查看应用实际集成或下载的模型、推理运行时与开源库，以及各自的项目来源和许可证。" +
                        "ML Kit 等闭源服务会单独标注。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    SettingsSection("权限与后台保活") {
        Text(
            text = "悬浮字幕需要显示在其他应用上层；长时间听写还需要系统允许应用在后台运行。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        PermissionStatus(
            title = "悬浮窗权限",
            granted = overlayGranted,
            grantedHint = "已授权，字幕可以悬浮在其他应用上方。",
            deniedHint = "未授权时字幕只在应用内显示，无法悬浮到其他应用上方。",
        )
        OutlinedButton(onClick = onRequestOverlay, modifier = Modifier.fillMaxWidth()) {
            Text("去授权")
        }

        PermissionStatus(
            title = "后台保活保护",
            granted = batteryExempt,
            grantedHint = "已加入电池优化白名单，锁屏后不易被系统终止。",
            deniedHint = "未加入白名单时，锁屏或切到后台后系统可能停止转录。",
        )
        OutlinedButton(onClick = onRequestBattery, modifier = Modifier.fillMaxWidth()) {
            Text("开启后台保护")
        }
        OutlinedButton(onClick = onOpenAppDetails, modifier = Modifier.fillMaxWidth()) {
            Text("应用详情 / 自启动设置")
        }
        Text(
            text = "国产 ROM 提示：MIUI / HyperOS、EMUI、ColorOS、OriginOS 等还需要在" +
                "「应用详情 → 电池 / 耗电管理」中允许后台活动，并在「自启动管理」中允许" +
                "本应用自启动，否则锁屏后悬浮字幕可能被系统清理。",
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
            text = if (granted) "已开启" else "未开启",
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
    unit: String = "毫秒",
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
                            contentDescription = "手动输入",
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
            title = { Text("设置$title") },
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
                            Text(if (inputUnit.isNotBlank()) "数值（$inputUnit）" else "数值")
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
                    Text("确定")
                }
            },
            dismissButton = {
                TextButton(onClick = { showInputDialog = false }) { Text("取消") }
            },
        )
    }
}
