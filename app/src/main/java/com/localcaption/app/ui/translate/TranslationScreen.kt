package com.localcaption.app.ui.translate

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localcaption.app.data.model.TranslationLanguage
import com.localcaption.app.data.prefs.AppSettings
import com.localcaption.app.translate.BackendStatus
import com.localcaption.app.translate.OnlineProvider
import com.localcaption.app.translate.TranslationBackendId
import com.localcaption.app.ui.common.MetaChip
import com.localcaption.app.ui.common.formatBytes
import com.localcaption.app.ui.common.rememberAppContainer
import kotlinx.coroutines.launch

/**
 * Translation engine management: pick a backend, download its model/language packs or configure
 * an online provider. No backend downloads anything automatically from the live view.
 */
@Composable
fun TranslationScreen() {
    val app = rememberAppContainer()
    val scope = rememberCoroutineScope()
    val manager = app.translationManager

    val settings by app.settingsRepository.settings
        .collectAsStateWithLifecycle(initialValue = AppSettings.DEFAULTS)
    val mlKitStatus by manager.mlKit.status.collectAsStateWithLifecycle()
    val mlKitDownloaded by manager.mlKit.downloadedPacks.collectAsStateWithLifecycle()
    val mlKitDownloading by manager.mlKit.downloadingPacks.collectAsStateWithLifecycle()
    val mlKitError by manager.mlKit.error.collectAsStateWithLifecycle()
    val liteStatus by manager.liteRt.status.collectAsStateWithLifecycle()
    val liteError by manager.liteRt.error.collectAsStateWithLifecycle()
    val onlineStatus by manager.online.status.collectAsStateWithLifecycle()
    val onlineError by manager.online.error.collectAsStateWithLifecycle()

    var message by remember { mutableStateOf<String?>(null) }
    val activeBackend = TranslationBackendId.fromKey(settings.translationBackend)
    val targetLanguage = TranslationLanguage.fromCode(settings.translationTargetLanguage)
        ?: TranslationLanguage.CHINESE

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            manager.liteRt.importFromUri(uri).onSuccess {
                message = "已导入本地模型"
            }.onFailure {
                message = "导入失败：${it.message ?: "未知错误"}"
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = "翻译引擎",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        item {
            Text(
                text = "字幕始终先显示原文；译文由所选引擎异步生成，不阻塞识别。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            BackendSelector(
                selected = activeBackend,
                onSelect = { backend ->
                    scope.launch {
                        app.settingsRepository.updateTranslationBackend(backend.key)
                        message = "已切换到 ${backend.label}"
                    }
                },
            )
        }
        item {
            TargetLanguageRow(
                target = targetLanguage,
                onSelect = { language ->
                    scope.launch {
                        app.settingsRepository.updateTranslationTargetLanguage(language.code)
                    }
                },
            )
        }
        message?.let { text ->
            item {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        item {
            MlKitSection(
                status = mlKitStatus,
                downloaded = mlKitDownloaded,
                downloading = mlKitDownloading,
                error = mlKitError,
                onDownload = { source, target ->
                    scope.launch {
                        message = "正在下载 ${source.displayName} / ${target.displayName} 语言包…"
                        val first = manager.mlKit.downloadPack(source)
                        if (first.isSuccess && source != target) {
                            manager.mlKit.downloadPack(target)
                        }
                        message = "语言包下载任务结束"
                    }
                },
                onDelete = { source, target ->
                    scope.launch {
                        manager.mlKit.deletePack(source)
                        if (source != target) manager.mlKit.deletePack(target)
                        message = "已删除语言包"
                    }
                },
                onDownloadPack = { language ->
                    scope.launch {
                        manager.mlKit.downloadPack(language)
                        message = "语言包任务结束：${language.displayName}"
                    }
                },
                onDeletePack = { language ->
                    scope.launch {
                        manager.mlKit.deletePack(language)
                        message = "已删除 ${language.displayName} 语言包"
                    }
                },
                onUsePair = { source, target ->
                    scope.launch {
                        app.settingsRepository.updateTranslationSourceLanguage(source.code)
                        app.settingsRepository.updateTranslationTargetLanguage(target.code)
                        app.settingsRepository.updateTranslationBackend(
                            TranslationBackendId.MLKIT.key,
                        )
                        message = "当前语言对：${source.displayName} → ${target.displayName}"
                    }
                },
                onRefresh = {
                    scope.launch { manager.mlKit.refreshDownloaded() }
                },
            )
        }
        item {
            LiteRtSection(
                status = liteStatus,
                error = liteError,
                catalog = manager.liteRt.catalog,
                selected = manager.liteRt.spec,
                isInstalled = { model -> manager.liteRt.isInstalled(model) },
                onSelect = { model -> manager.liteRt.selectModel(model) },
                onDownload = { manager.liteRt.startDownload() },
                onCancel = { manager.liteRt.cancelDownload() },
                onDelete = {
                    manager.liteRt.deleteModel()
                    message = "已删除本地翻译模型"
                },
                onImport = { importLauncher.launch(arrayOf("*/*")) },
            )
        }
        item {
            OnlineSection(
                status = onlineStatus,
                error = onlineError,
                settings = settings,
                apiKeyStore = manager.apiKeyStore,
                initialProvider = OnlineProvider.fromKey(settings.onlineProvider),
                target = targetLanguage,
                onSaved = { provider, baseUrl, model, key ->
                    scope.launch {
                        app.settingsRepository.updateOnlineProvider(provider.key)
                        app.settingsRepository.updateOnlineBaseUrl(baseUrl)
                        app.settingsRepository.updateOnlineModel(model)
                        manager.online.saveApiKey(provider, key)
                        manager.online.updateConfig(
                            settings.copy(
                                onlineProvider = provider.key,
                                onlineBaseUrl = baseUrl,
                                onlineModel = model,
                            ),
                        )
                        message = "在线翻译配置已保存"
                    }
                },
                onTest = { provider, baseUrl, model, key ->
                    scope.launch {
                        app.settingsRepository.updateOnlineProvider(provider.key)
                        app.settingsRepository.updateOnlineBaseUrl(baseUrl)
                        app.settingsRepository.updateOnlineModel(model)
                        manager.online.saveApiKey(provider, key)
                        manager.online.updateConfig(
                            settings.copy(
                                onlineProvider = provider.key,
                                onlineBaseUrl = baseUrl,
                                onlineModel = model,
                            ),
                        )
                        manager.testOnline(targetLanguage).fold(
                            onSuccess = { message = "连接成功：${it.text}" },
                            onFailure = { message = "连接失败：${it.message ?: "未知错误"}" },
                        )
                    }
                },
            )
        }
        item {
            Text(
                text = "提示：在线引擎会把字幕文本发送到你配置的服务；默认本地引擎不需要网络。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
    }

    LaunchedEffect(Unit) {
        manager.online.updateConfig(settings)
        manager.mlKit.refreshDownloaded()
        manager.liteRt.refreshStatus()
    }
}

@Composable
private fun BackendSelector(
    selected: TranslationBackendId,
    onSelect: (TranslationBackendId) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("当前引擎", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TranslationBackendId.entries.forEach { backend ->
                FilterChip(
                    selected = selected == backend,
                    onClick = { onSelect(backend) },
                    leadingIcon = {
                        Icon(
                            imageVector = when (backend) {
                                TranslationBackendId.MLKIT -> Icons.Filled.Translate
                                TranslationBackendId.LITERT -> Icons.Filled.Memory
                                TranslationBackendId.ONLINE -> Icons.Filled.Cloud
                            },
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = { Text(backend.label) },
                )
            }
        }
    }
}

@Composable
private fun TargetLanguageRow(
    target: TranslationLanguage,
    onSelect: (TranslationLanguage) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("目标语言", style = MaterialTheme.typography.labelLarge)
        Box {
            AssistChip(
                onClick = { expanded = true },
                label = { Text(target.displayName) },
            )
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                TranslationLanguage.targets.forEach { language ->
                    DropdownMenuItem(
                        text = { Text(language.displayName) },
                        onClick = {
                            expanded = false
                            onSelect(language)
                        },
                    )
                }
            }
        }
    }
}

private data class MlKitPair(
    val source: TranslationLanguage,
    val target: TranslationLanguage,
) {
    val label: String
        get() = "${source.displayName} → ${target.displayName}"
}

@Composable
private fun MlKitSection(
    status: BackendStatus,
    downloaded: Set<String>,
    downloading: Set<String>,
    error: String?,
    onDownload: (TranslationLanguage, TranslationLanguage) -> Unit,
    onDelete: (TranslationLanguage, TranslationLanguage) -> Unit,
    onDownloadPack: (TranslationLanguage) -> Unit,
    onDeletePack: (TranslationLanguage) -> Unit,
    onUsePair: (TranslationLanguage, TranslationLanguage) -> Unit,
    onRefresh: () -> Unit,
) {
    val pairs = remember {
        listOf(
            MlKitPair(TranslationLanguage.ENGLISH, TranslationLanguage.CHINESE),
            MlKitPair(TranslationLanguage.CHINESE, TranslationLanguage.ENGLISH),
            MlKitPair(TranslationLanguage.JAPANESE, TranslationLanguage.CHINESE),
            MlKitPair(TranslationLanguage.KOREAN, TranslationLanguage.CHINESE),
            MlKitPair(TranslationLanguage.SPANISH, TranslationLanguage.CHINESE),
            MlKitPair(TranslationLanguage.FRENCH, TranslationLanguage.CHINESE),
            MlKitPair(TranslationLanguage.GERMAN, TranslationLanguage.CHINESE),
            MlKitPair(TranslationLanguage.RUSSIAN, TranslationLanguage.CHINESE),
        )
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Translate, contentDescription = null)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                ) {
                    Text("ML Kit 端侧翻译", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Google Play 服务 · 每个语言方向约 35MB",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onRefresh) { Text("刷新") }
            }
            Text(
                text = statusLabel(status),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (status is BackendStatus.Unsupported) {
                Text(
                    text = status.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            pairs.forEach { pair ->
                val sourceReady = pair.source.code in downloaded
                val targetReady = pair.target.code in downloaded
                val ready = pair.source == pair.target || (sourceReady && targetReady)
                val busy = pair.source.code in downloading || pair.target.code in downloading
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(pair.label, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = when {
                                busy -> "下载中…"
                                ready -> "已安装"
                                sourceReady || targetReady -> "缺少 ${if (!sourceReady) pair.source.displayName else pair.target.displayName} 包"
                                else -> "未安装"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (ready) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    if (ready) {
                        TextButton(onClick = { onUsePair(pair.source, pair.target) }) { Text("设为当前") }
                        TextButton(onClick = { onDelete(pair.source, pair.target) }) {
                            Text("删除", color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onDownload(pair.source, pair.target) },
                            enabled = !busy && status !is BackendStatus.Unsupported,
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("下载", modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
            }
            Text(
                text = "语言包（可单独下载，供上方目标语言使用）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TranslationLanguage.targets.forEach { language ->
                    val installed = language.code in downloaded
                    val busy = language.code in downloading
                    AssistChip(
                        onClick = {
                            if (installed) onDeletePack(language) else onDownloadPack(language)
                        },
                        enabled = !busy && status !is BackendStatus.Unsupported,
                        label = {
                            Text(
                                when {
                                    busy -> "${language.displayName}…"
                                    installed -> "${language.displayName} ✓"
                                    else -> "${language.displayName} ↓"
                                },
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LiteRtSection(
    status: BackendStatus,
    error: String?,
    catalog: List<com.localcaption.app.translate.LiteRtModelSpec>,
    selected: com.localcaption.app.translate.LiteRtModelSpec,
    isInstalled: (com.localcaption.app.translate.LiteRtModelSpec) -> Boolean,
    onSelect: (com.localcaption.app.translate.LiteRtModelSpec) -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onImport: () -> Unit,
) {
    val installed = isInstalled(selected)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Memory, contentDescription = null)
                Text(
                    text = "本地 LLM（LiteRT-LM）",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                )
                MetaChip(text = formatBytes(selected.sizeBytes))
            }
            Text(
                text = "${selected.displayName} · 完全离线 · 首次加载需要几秒",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            catalog.forEach { model ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(model.displayName, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "${formatBytes(model.sizeBytes)} · ${model.description}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (isInstalled(model)) {
                        MetaChip(text = "已安装")
                    }
                    if (model.id == selected.id) {
                        MetaChip(
                            text = "当前",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    } else {
                        TextButton(onClick = { onSelect(model) }) { Text("选择") }
                    }
                }
            }
            Text(
                text = statusLabel(status),
                style = MaterialTheme.typography.bodySmall,
                color = when (status) {
                    is BackendStatus.Error -> MaterialTheme.colorScheme.error
                    is BackendStatus.Ready -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (status is BackendStatus.Downloading && status.progress > 0f) {
                LinearProgressIndicator(
                    progress = { status.progress },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (status is BackendStatus.Downloading || status is BackendStatus.Loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (installed) {
                    OutlinedButton(onClick = onDelete) {
                        Text("删除模型", color = MaterialTheme.colorScheme.error)
                    }
                } else if (status is BackendStatus.Downloading) {
                    OutlinedButton(onClick = onCancel) { Text("取消下载") }
                } else {
                    Button(onClick = onDownload) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("下载模型", modifier = Modifier.padding(start = 4.dp))
                    }
                }
                OutlinedButton(onClick = onImport) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("本地导入", modifier = Modifier.padding(start = 4.dp))
                }
            }
            Text(
                text = "本地导入支持任意兼容的 .litertlm 模型；导入会替换当前模型。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OnlineSection(
    status: BackendStatus,
    error: String?,
    settings: AppSettings,
    apiKeyStore: com.localcaption.app.translate.TranslationApiKeyStore,
    initialProvider: OnlineProvider,
    target: TranslationLanguage,
    onSaved: (OnlineProvider, String, String, String) -> Unit,
    onTest: (OnlineProvider, String, String, String) -> Unit,
) {
    var provider by remember { mutableStateOf(initialProvider) }
    var baseUrl by remember { mutableStateOf(settings.onlineBaseUrl) }
    var model by remember { mutableStateOf(settings.onlineModel) }
    var apiKey by remember { mutableStateOf(apiKeyStore.getKey(initialProvider.key)) }
    var providerMenu by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Cloud, contentDescription = null)
                Text(
                    text = "在线 API",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                )
                MetaChip(
                    text = if (status is BackendStatus.Ready) "已配置" else "未配置",
                    containerColor = if (status is BackendStatus.Ready) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                )
            }
            Text(
                text = "文本会发送到该服务；默认关闭，仅在选中在线引擎时使用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            Box {
                AssistChip(
                    onClick = { providerMenu = true },
                    label = { Text(provider.displayName) },
                )
                DropdownMenu(expanded = providerMenu, onDismissRequest = { providerMenu = false }) {
                    OnlineProvider.entries.forEach { item ->
                        DropdownMenuItem(
                            text = { Text(item.displayName) },
                            onClick = {
                                providerMenu = false
                                provider = item
                                baseUrl = item.defaultBaseUrl
                                model = item.defaultModel
                                apiKey = apiKeyStore.getKey(item.key)
                            },
                        )
                    }
                }
            }
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = { Text("Base URL / 服务地址") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (provider == OnlineProvider.OPENAI) {
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("模型名（OpenAI 兼容）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("API Key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onSaved(provider, baseUrl, model, apiKey) },
                ) {
                    Text("保存配置")
                }
                OutlinedButton(onClick = { onTest(provider, baseUrl, model, apiKey) }) {
                    Text("测试连接")
                }
            }
            Text(
                text = "测试会把 “Hello, this is a translation test.” 翻译成 ${target.displayName}。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun statusLabel(status: BackendStatus): String = when (status) {
    BackendStatus.NotConfigured -> "未配置 / 未下载"
    is BackendStatus.Downloading -> status.text
    is BackendStatus.Loading -> status.text
    BackendStatus.Ready -> "就绪"
    is BackendStatus.Error -> "错误：${status.message}"
    is BackendStatus.Unsupported -> "不支持"
}
