@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.localcaption.app.ui.models

import androidx.compose.foundation.layout.FlowRow

import com.localcaption.app.R
import com.localcaption.app.localText
import androidx.compose.ui.res.stringResource

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localcaption.app.asr.ModelSpec
import com.localcaption.app.asr.ModelTaskPhase
import com.localcaption.app.asr.ModelTaskState
import com.localcaption.app.asr.NativeStatus
import com.localcaption.app.ui.common.MetaChip
import com.localcaption.app.ui.common.formatBytes
import com.localcaption.app.ui.common.rememberAppContainer

/**
 * Model manager: download/import/delete the offline model bundles and inspect whether the
 * native sherpa-onnx and Smart Turn ONNX Runtime bridges are available.
 *
 * All task state lives in [com.localcaption.app.asr.ModelManager], so switching tabs no
 * longer loses an in-flight download or resets its progress.
 */
@Composable
fun ModelManagerScreen() {
    val app = rememberAppContainer()

    val specs = remember { app.modelManager.specs() }
    val managerState by app.modelManager.state.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        app.modelManager.requestInstalledRefresh()
    }

    val nativeStatus by app.modelManager.nativeStatus.collectAsStateWithLifecycle()

    var importTarget by remember { mutableStateOf<ModelSpec?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val spec = importTarget
        importTarget = null
        if (uri == null || spec == null) return@rememberLauncherForActivityResult
        app.modelManager.startImport(spec, uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.model_models),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )

        managerState.lastMessage?.let { text ->
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "native-status", contentType = "status") {
                nativeStatus?.let { NativeStatusCard(it) } ?: Text(localText(R.string.model_checking_speech_engine))
            }

            items(items = specs, key = { it.id }) { spec ->
                ModelCard(
                    spec = spec,
                    installed = spec.id in managerState.installedIds,
                    task = managerState.activeTasks[spec.id],
                    onDownload = { app.modelManager.startDownload(spec) },
                    onImport = {
                        importTarget = spec
                        importLauncher.launch(arrayOf("*/*"))
                    },
                    onCancel = { app.modelManager.cancelTask(spec.id) },
                    onDelete = { app.modelManager.deleteModel(spec) },
                )
            }

            item(key = "footer") {
                Text(
                    text = localText(R.string.model_uninstalling_this_app_deletes_its_private_model) +
                        localText(R.string.model_downloads_use_github_releases_and_hugging_face) +
                        localText(R.string.model_smart_turn_v3_2_uses_a_pinned),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun NativeStatusCard(status: NativeStatus) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Memory,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(R.string.model_native_sherpa_onnx),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                )
            }
            NativeStatusRow(localText(R.string.model_offline_speech_offlinerecognizer), status.asr)
            NativeStatusRow(localText(R.string.model_voice_detection_silero_vad), status.vad)
            NativeStatusRow(localText(R.string.model_speaker_embeddings), status.speaker)
            NativeStatusRow(localText(R.string.model_smart_turn_onnx_runtime), status.smartTurn)
            Text(
                text = if (status.asr) {
                    localText(R.string.model_native_libraries_loaded_ready_to_transcribe)
                } else {
                    localText(R.string.model_missing_aar_add_sherpa_onnx_aar_to) +
                        localText(R.string.model_to_enable_transcription_and_speaker_detection)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!status.smartTurn) {
                Text(
                    text = localText(R.string.model_smart_turn_requires_the_onnx_runtime_java) +
                        localText(R.string.model_without_it_silero_detects_pauses_instead),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun NativeStatusRow(label: String, available: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = if (available) Icons.Filled.CheckCircle else Icons.Filled.Cancel,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = if (available) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.error
            },
        )
        Text(
            text = stringResource(R.string.model_component_status, label, if (available) localText(R.string.available) else localText(R.string.unavailable)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Chinese label of a [ModelTaskPhase]. */
private fun ModelTaskPhase.label(): String = when (this) {
    ModelTaskPhase.DOWNLOADING -> localText(R.string.model_downloading)
    ModelTaskPhase.EXTRACTING -> localText(R.string.model_extracting)
    ModelTaskPhase.IMPORTING -> localText(R.string.model_importing)
    ModelTaskPhase.VERIFYING -> localText(R.string.model_verifying_files)
}

/** Status line shown under the progress bar. */
private fun ModelTaskState.statusText(): String {
    val label = phase.label()
    return when {
        phase == ModelTaskPhase.VERIFYING -> "$label…"
        totalBytes > 0L -> {
            val percent = (progress * 100).toInt()
            val readText = if (bytesRead > 0L) formatBytes(bytesRead) else "0 MB"
            "$label $percent%（$readText / ${formatBytes(totalBytes)}）"
        }

        bytesRead > 0L -> "$label ${formatBytes(bytesRead)}"
        else -> label
    }
}

@Composable
private fun ModelCard(
    spec: ModelSpec,
    installed: Boolean,
    task: ModelTaskState?,
    onDownload: () -> Unit,
    onImport: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val busy = task != null
    val uriHandler = LocalUriHandler.current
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = spec.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = spec.requiredFiles.joinToString("、").ifBlank { spec.fileName },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                MetaChip(
                    text = when {
                        busy -> localText(R.string.model_processing)
                        installed -> localText(R.string.model_installed)
                        else -> localText(R.string.model_not_installed)
                    },
                    containerColor = if (installed) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    contentColor = if (installed) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                MetaChip(text = formatBytes(spec.approxSizeBytes))
                MetaChip(
                    text = if (spec.isAsrModel) localText(R.string.model_speech_model) else localText(R.string.model_helper_model),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                spec.license?.let { license ->
                    MetaChip(text = license)
                }
            }

            spec.notesRes?.let { noteRes ->
                val note = stringResource(noteRes)
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (task != null) {
                if (task.isDeterminate) {
                    LinearProgressIndicator(
                        progress = { task.progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Text(
                    text = task.statusText(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedButton(onClick = onDownload, enabled = !busy) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (installed) localText(R.string.model_download_again) else localText(R.string.model_download),
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                TextButton(onClick = onImport, enabled = !busy) {
                    Icon(
                        imageVector = Icons.Filled.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(text = localText(R.string.service_import), modifier = Modifier.padding(start = 6.dp))
                }
                if (busy) {
                    TextButton(onClick = onCancel) {
                        Text(text = localText(R.string.service_cancel), color = MaterialTheme.colorScheme.error)
                    }
                } else if (installed) {
                    TextButton(onClick = onDelete) {
                        Text(text = localText(R.string.history_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
                spec.sourceUrl?.let { url ->
                    TextButton(
                        onClick = {
                            runCatching { uriHandler.openUri(url) }
                        },
                    ) {
                        Text(text = localText(R.string.model_source))
                    }
                }
            }
        }
    }
}
