@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.localcaption.app.ui.history

import androidx.compose.foundation.layout.FlowRow

import com.localcaption.app.R
import com.localcaption.app.localText
import androidx.compose.ui.res.stringResource


import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localcaption.app.data.db.SessionEntity
import com.localcaption.app.ui.common.MetaChip
import com.localcaption.app.ui.common.audioSourceLabel
import com.localcaption.app.ui.common.formatDuration
import com.localcaption.app.ui.common.formatSessionDate
import com.localcaption.app.ui.common.rememberAppContainer
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Searchable list of recorded sessions with single delete and batch multi-select delete
 * (entered via the top-right "批量管理" button or by long-pressing any session card).
 */
@Composable
fun HistoryListScreen(onOpenSession: (Long) -> Unit) {
    val app = rememberAppContainer()
    val reprocessStatus by app.recordingReprocessTasks.status.collectAsStateWithLifecycle()
    val processingId = reprocessStatus?.request?.session?.id
    val scope = rememberCoroutineScope()
    var sharing by remember { mutableStateOf(false) }
    var duplicating by remember { mutableStateOf(false) }

    val sessions by remember(app) { app.transcriptionRepository.observeSessions() }
        .collectAsStateWithLifecycle(initialValue = emptyList())

    var query by rememberSaveable { mutableStateOf("") }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var pendingDelete by remember { mutableStateOf<SessionEntity?>(null) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val filtered = remember(sessions, query) {
        val needle = query.trim()
        if (needle.isEmpty()) {
            sessions
        } else {
            sessions.filter { it.title.contains(needle, ignoreCase = true) }
        }
    }

    val filteredIds = remember(filtered, selectionMode) {
        if (selectionMode) filtered.mapTo(mutableSetOf()) { it.id } else emptySet()
    }
    val allFilteredSelected = filtered.isNotEmpty() && filteredIds.all { it in selectedIds }

    fun exitSelectionMode() {
        selectionMode = false
        selectedIds = emptySet()
    }

    fun toggleSelect(sessionId: Long) {
        selectedIds = if (sessionId in selectedIds) {
            selectedIds - sessionId
        } else {
            selectedIds + sessionId
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (selectionMode) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconButton(onClick = { exitSelectionMode() }) {
                    Icon(imageVector = Icons.Filled.Close, contentDescription = localText(R.string.history_cancel_selection))
                }
                Text(
                    text = stringResource(R.string.history_selected, selectedIds.size),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = {
                        selectedIds = if (allFilteredSelected) {
                            selectedIds - filteredIds
                        } else {
                            selectedIds + filteredIds
                        }
                    },
                    enabled = filtered.isNotEmpty(),
                ) {
                    Text(if (allFilteredSelected) localText(R.string.history_clear_all) else localText(R.string.history_select_all))
                }
                HistoryShareButton(
                    sessions = sessions.filter { it.id in selectedIds },
                    onBusy = { sharing = it },
                    onError = { message = it },
                )
                IconButton(
                    enabled = selectedIds.isNotEmpty() && !duplicating,
                    onClick = {
                        val ids = selectedIds.toList()
                        duplicating = true
                        scope.launch {
                            try {
                                val copies = app.transcriptionRepository.duplicateSessions(ids)
                                message = localText(R.string.history_copies_created, copies.size)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                message = localText(R.string.history_could_not_copy, failure.message ?: localText(R.string.unknown_error))
                            } finally {
                                duplicating = false
                            }
                        }
                    },
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = localText(R.string.history_make_a_copy))
                }
                Button(
                    onClick = { showBatchDeleteConfirm = true },
                    enabled = selectedIds.isNotEmpty() && processingId !in selectedIds && !duplicating && !sharing,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.history_delete))
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.history_history),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (sessions.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            selectionMode = true
                            selectedIds = emptySet()
                        },
                    ) {
                        Text(stringResource(R.string.history_select))
                    }
                }
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text(localText(R.string.history_search_titles)) },
            leadingIcon = {
                Icon(imageVector = Icons.Filled.Search, contentDescription = null)
            },
            shape = RoundedCornerShape(16.dp),
        )

        message?.let { text ->
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        when {
            sessions.isEmpty() -> EmptyHistory(localText(R.string.history_no_recordings_yet_start_a_session_in))
            filtered.isEmpty() -> EmptyHistory(localText(R.string.history_no_matches_for, query.trim()))
            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(items = filtered, key = { it.id }) { session ->
                    SessionRow(
                        session = session,
                        reprocessSummary = reprocessStatus?.takeIf { processingId == session.id }?.summary,
                        selectionMode = selectionMode,
                        selected = session.id in selectedIds,
                        onClick = {
                            if (selectionMode) {
                                toggleSelect(session.id)
                            } else {
                                onOpenSession(session.id)
                            }
                        },
                        onLongClick = {
                            if (!selectionMode) {
                                selectionMode = true
                                selectedIds = setOf(session.id)
                            } else {
                                toggleSelect(session.id)
                            }
                        },
                        onDelete = { pendingDelete = session },
                    )
                }
            }
        }
    }

    pendingDelete?.let { session ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.history_delete_recording)) },
            text = {
                Text(stringResource(R.string.history_this_permanently_deletes_its_captions_speaker_information, session.title))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        scope.launch {
                            runCatching {
                                app.transcriptionRepository.deleteSession(session.id)
                            }.onSuccess {
                                message = localText(R.string.history_deleted, session.title)
                            }.onFailure {
                                message = localText(R.string.history_could_not_delete, it.message ?: localText(R.string.unknown_error))
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.history_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(localText(R.string.service_cancel)) }
            },
        )
    }

    if (showBatchDeleteConfirm && selectedIds.isNotEmpty()) {
        val idsToDelete = selectedIds.toList()
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            title = { Text(stringResource(R.string.history_delete_selected_recordings, idsToDelete.size)) },
            text = {
                Text(stringResource(R.string.history_all_selected_recordings_their_captions_speaker_information, idsToDelete.size))
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBatchDeleteConfirm = false
                        exitSelectionMode()
                        scope.launch {
                            runCatching {
                                idsToDelete.forEach { id ->
                                    app.transcriptionRepository.deleteSession(id)
                                }
                            }.onSuccess {
                                message = localText(R.string.history_deleted_302, idsToDelete.size)
                            }.onFailure {
                                message = localText(R.string.history_could_not_delete_selection, it.message ?: localText(R.string.unknown_error))
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.history_delete_304))
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) { Text(localText(R.string.service_cancel)) }
            },
        )
    }
}

@Composable
private fun ColumnScope.EmptyHistory(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.History,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
                tint = MaterialTheme.colorScheme.outline,
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionRow(
    session: SessionEntity,
    reprocessSummary: String?,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val durationMs = session.endedAt?.let { it - session.startedAt }
        ?: (System.currentTimeMillis() - session.startedAt)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = if (selected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 10.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selectionMode) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = { onClick() },
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = if (selectionMode) 2.dp else 4.dp),
                ) {
                    Text(
                        text = session.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = remember(session.startedAt) { formatSessionDate(session.startedAt) },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    reprocessSummary?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
                if (!selectionMode) {
                    IconButton(onClick = onDelete, enabled = reprocessSummary == null) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = localText(R.string.history_delete),
                            tint = MaterialTheme.colorScheme.outline,
                        )
                    }
                }
            }

            FlowRow(
                modifier = Modifier.padding(
                    start = if (selectionMode) 48.dp else 4.dp,
                    end = 10.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                MetaChip(
                    text = audioSourceLabel(session.audioSource),
                    icon = Icons.Filled.Mic,
                )
                MetaChip(
                    text = session.asrModel.displayName,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                MetaChip(
                    text = remember(durationMs) { formatDuration(durationMs) },
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
