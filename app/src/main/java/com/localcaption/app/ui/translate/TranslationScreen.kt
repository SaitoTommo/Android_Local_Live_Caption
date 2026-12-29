@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.localcaption.app.ui.translate

import androidx.compose.foundation.layout.FlowRow

import com.localcaption.app.R
import com.localcaption.app.localText
import androidx.compose.ui.res.stringResource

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.material3.IconButton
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
fun TranslationScreen(onOpenHome: () -> Unit = {}) {
    val app = rememberAppContainer()
    val scope = rememberCoroutineScope()
    val manager = app.translationManager

    val settings by app.settingsRepository.uiSettings.collectAsStateWithLifecycle()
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
                message = localText(R.string.translation_local_model_imported)
            }.onFailure {
                message = localText(R.string.translation_import_failed, it.message ?: localText(R.string.unknown_error))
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                IconButton(onClick = onOpenHome) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = localText(R.string.translation_back_to_home),
                    )
                }
                Text(
                    text = stringResource(R.string.live_translation),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        item {
            BackendSelector(
                selected = activeBackend,
                onSelect = { backend ->
                    scope.launch {
                        app.settingsRepository.updateTranslationBackend(backend.key)
                        message = localText(R.string.translation_switched_to, backend.label)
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
        if (activeBackend == TranslationBackendId.MLKIT) {
            item(key = "mlkit", contentType = "mlkit") {
                MlKitSection(
                    status = mlKitStatus,
                downloaded = mlKitDownloaded,
                downloading = mlKitDownloading,
                error = mlKitError,
                onDownload = { source, target ->
                    scope.launch {
                        message = localText(R.string.translation_downloading_and_packs, source.displayName, target.displayName)
                        val first = manager.mlKit.downloadPack(source)
                        if (first.isSuccess && source != target) {
                            manager.mlKit.downloadPack(target)
                        }
                        message = localText(R.string.translation_language_pack_download_finished)
                    }
                },
                onDelete = { source, target ->
                    scope.launch {
                        manager.mlKit.deletePack(source)
                        if (source != target) manager.mlKit.deletePack(target)
                        message = localText(R.string.translation_language_packs_removed)
                    }
                },
                onDownloadPack = { language ->
                    scope.launch {
                        manager.mlKit.downloadPack(language)
                        message = localText(R.string.translation_language_pack_task_finished, language.displayName)
                    }
                },
                onDeletePack = { language ->
                    scope.launch {
                        manager.mlKit.deletePack(language)
                        message = localText(R.string.translation_removed_pack, language.displayName)
                    }
                },
                onUsePair = { source, target ->
                    scope.launch {
                        app.settingsRepository.updateTranslationSourceLanguage(source.code)
                        app.settingsRepository.updateTranslationTargetLanguage(target.code)
                        app.settingsRepository.updateTranslationBackend(
                            TranslationBackendId.MLKIT.key,
                        )
                        message = localText(R.string.translation_current_pair, source.displayName, target.displayName)
                    }
                },
                onRefresh = {
                    scope.launch { manager.mlKit.refreshDownloaded() }
                },
                )
            }
        }
        if (activeBackend == TranslationBackendId.LITERT) {
            item(key = "litert", contentType = "litert") {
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
                    message = localText(R.string.translation_local_translation_model_removed)
                },
                    onImport = { importLauncher.launch(arrayOf("*/*")) },
                )
            }
        }
        if (activeBackend == TranslationBackendId.ONLINE) {
            item(key = "online", contentType = "online") {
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
                        message = localText(R.string.translation_online_settings_saved)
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
                            onSuccess = { message = localText(R.string.translation_connected, it.text) },
                            onFailure = { message = localText(R.string.translation_connection_failed, it.message ?: localText(R.string.unknown_error)) },
                        )
                    }
                    },
                )
            }
            item {
                Text(
                    text = stringResource(R.string.translation_online_translation_sends_caption_text_to_your),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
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
        Text(stringResource(R.string.translation_translation_engine), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    Text(stringResource(R.string.translation_on_device_ml_kit), style = MaterialTheme.typography.titleMedium)
                    Text(
                        localText(R.string.translation_google_play_services_about_35_mb_per),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onRefresh) { Text(localText(R.string.translation_refresh)) }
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
                                busy -> localText(R.string.translation_downloading)
                                ready -> localText(R.string.model_installed)
                                sourceReady || targetReady -> localText(R.string.translation_missing_pack, if (!sourceReady) pair.source.displayName else pair.target.displayName)
                                else -> localText(R.string.model_not_installed)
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
                        TextButton(onClick = { onUsePair(pair.source, pair.target) }) { Text(localText(R.string.translation_use)) }
                        TextButton(onClick = { onDelete(pair.source, pair.target) }) {
                            Text(stringResource(R.string.history_delete), color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onDownload(pair.source, pair.target) },
                            enabled = !busy && status !is BackendStatus.Unsupported,
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(stringResource(R.string.model_download), modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
            }
            Text(
                text = stringResource(R.string.translation_individual_language_packs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(TranslationLanguage.targets, key = { it.code }) { language ->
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
                    text = stringResource(R.string.translation_local_llm_litert_lm),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                )
                MetaChip(text = formatBytes(selected.sizeBytes))
            }
            Text(
                text = stringResource(R.string.translation_offline_first_load_takes_a_few_seconds, selected.displayName),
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
                        MetaChip(text = localText(R.string.model_installed))
                    }
                    if (model.id == selected.id) {
                        MetaChip(
                            text = stringResource(R.string.translation_active),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    } else {
                        TextButton(onClick = { onSelect(model) }) { Text(localText(R.string.translation_select)) }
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
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (installed) {
                    OutlinedButton(onClick = onDelete) {
                        Text(stringResource(R.string.translation_remove_model), color = MaterialTheme.colorScheme.error)
                    }
                } else if (status is BackendStatus.Downloading) {
                    OutlinedButton(onClick = onCancel) { Text(localText(R.string.translation_cancel_download)) }
                } else {
                    Button(onClick = onDownload) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(stringResource(R.string.translation_download_model), modifier = Modifier.padding(start = 4.dp))
                    }
                }
                OutlinedButton(onClick = onImport) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(stringResource(R.string.service_import), modifier = Modifier.padding(start = 4.dp))
                }
            }
            Text(
                text = stringResource(R.string.translation_import_a_compatible_litertlm_file_to_replace),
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
                    text = stringResource(R.string.engine_online_api),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                )
                MetaChip(
                    text = if (status is BackendStatus.Ready) localText(R.string.translation_configured) else localText(R.string.translation_not_set_up),
                    containerColor = if (status is BackendStatus.Ready) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                )
            }
            Text(
                text = stringResource(R.string.translation_sends_text_to_this_provider_only_when),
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
                label = { Text(stringResource(R.string.translation_base_url)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (provider == OnlineProvider.OPENAI) {
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text(stringResource(R.string.translation_model_openai_compatible)) },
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
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onSaved(provider, baseUrl, model, apiKey) },
                ) {
                    Text(stringResource(R.string.translation_save))
                }
                OutlinedButton(onClick = { onTest(provider, baseUrl, model, apiKey) }) {
                    Text(stringResource(R.string.translation_test))
                }
            }
            Text(
                text = stringResource(R.string.translation_translate_hello_this_is_a_translation_test, target.displayName),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun statusLabel(status: BackendStatus): String = when (status) {
    BackendStatus.NotConfigured -> localText(R.string.translation_not_set_up_or_downloaded)
    is BackendStatus.Downloading -> status.text
    is BackendStatus.Loading -> status.text
    BackendStatus.Ready -> localText(R.string.translation_ready)
    is BackendStatus.Error -> localText(R.string.translation_error, status.message)
    is BackendStatus.Unsupported -> localText(R.string.translation_unsupported)
}
