package com.localcaption.app.ui.history

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.DialogProperties
import com.localcaption.app.asr.ReprocessOptions
import com.localcaption.app.data.db.SegmentEntity
import com.localcaption.app.data.db.SessionEntity
import com.localcaption.app.data.db.SpeakerEntity
import com.localcaption.app.data.repository.TranscriptionRepository
import com.localcaption.app.ui.common.formatDuration
import com.localcaption.app.service.RecordingReprocessTasks
import com.localcaption.app.service.ReprocessRequest
import com.localcaption.app.service.ReprocessStatus
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun RecordingReprocessDialog(
    session: SessionEntity,
    audio: File,
    original: List<SegmentEntity>,
    speakers: List<SpeakerEntity>,
    tasks: RecordingReprocessTasks,
    status: ReprocessStatus?,
    repository: TranscriptionRepository,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var options by remember { mutableStateOf(ReprocessOptions(true, true, true)) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var speakerCount by remember { mutableStateOf("") }
    val current = status?.takeIf { it.request.session.id == session.id }
    val request = current?.request
    val running = current?.running == true
    val ready = current?.ready == true
    val preview = current?.preview.orEmpty()
    val count = speakerCount.toIntOrNull()
    val validCount = !options.speakers || speakerCount.isEmpty() || (count != null && count in 1..32)
    val listState = rememberLazyListState()
    LaunchedEffect(current?.cueCount, running) {
        if (running && preview.isNotEmpty()) listState.scrollToItem(preview.lastIndex)
    }

    fun moveToBackground() {
        request?.let(tasks::moveToBackground)
        onDismiss()
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { moveToBackground() }

    fun close() {
        if (saving || running) return
        request?.let(tasks::clear)
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = ::close,
        properties = DialogProperties(
            dismissOnBackPress = current == null && !saving,
            dismissOnClickOutside = current == null && !saving,
        ),
        title = { Text(if (ready) "重新处理成功" else "重新处理录音") },
        text = {
            Column {
                if (!running && !ready) {
                    ReprocessCheckbox("重新识别文字", options.text, !options.boundaries) {
                        options = options.copy(text = it)
                    }
                    ReprocessCheckbox("重新断句", options.boundaries, true) {
                        options = options.copy(boundaries = it, text = options.text || it)
                    }
                    ReprocessCheckbox("重新识别说话人", options.speakers, true) {
                        options = options.copy(speakers = it)
                    }
                    if (options.speakers) {
                        OutlinedTextField(
                            value = speakerCount,
                            onValueChange = { speakerCount = it.filter(Char::isDigit).take(2) },
                            label = { Text("说话人人数（留空自动识别）") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            isError = !validCount,
                            supportingText = if (validCount) null else ({ Text("请输入 1 至 32 人") }),
                            singleLine = true,
                        )
                    }
                    if (options.boundaries) Text("重新断句需要重新识别文字，才能把原来混在同一句的内容拆开。")
                }
                if (running) {
                    Text(current?.stage.orEmpty())
                    Text("已生成 ${current?.cueCount ?: 0} 段字幕")
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (ready) Text("共 ${preview.size} 段。确认后将替换原字幕。")
                if (preview.isNotEmpty()) {
                    val labels = request?.speakers.orEmpty().associate { it.id to it.label }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(preview.size) { index ->
                            val cue = preview[index]
                            val label = cue.speakerLabel ?: labels[cue.segment.speakerId]
                            val timestamp = formatDuration(cue.segment.startMs)
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(10.dp)) {
                                    Text(listOfNotNull(timestamp, label).joinToString("  "))
                                    Text(cue.segment.text)
                                }
                            }
                        }
                    }
                }
                (error ?: current?.error)?.let { Text(it) }
            }
        },
        confirmButton = {
            when {
                running -> TextButton(onClick = {
                    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                            context, Manifest.permission.POST_NOTIFICATIONS,
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        moveToBackground()
                    }
                }) { Text("转到后台") }
                ready && request != null -> TextButton(
                    enabled = !saving,
                    onClick = {
                        saving = true
                        error = null
                        scope.launch {
                            try {
                                repository.applyReprocessedCues(
                                    session.id, request.original, request.speakers, preview, request.options.speakers,
                                )
                                tasks.clear(request)
                                onSaved()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                error = failure.message ?: "保存失败"
                            } finally {
                                saving = false
                            }
                        }
                    },
                ) { Text("替换字幕") }
                else -> TextButton(
                    enabled = validCount && (status == null || current != null) &&
                        (options.text || options.boundaries || options.speakers),
                    onClick = {
                        error = null
                        request?.let(tasks::clear)
                        try {
                            tasks.start(ReprocessRequest(
                                session, audio, original, speakers, options.copy(expectedSpeakers = count),
                            ))
                        } catch (failure: Exception) {
                            error = failure.message ?: "无法开始录音处理"
                        }
                    },
                ) { Text("开始处理") }
            }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = {
                if (running && request != null) {
                    tasks.cancel(request)
                    onDismiss()
                } else {
                    close()
                }
            }) { Text(if (running) "取消处理" else "关闭") }
        },
    )
}

@Composable
private fun ReprocessCheckbox(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange, enabled = enabled)
        Text(label)
    }
}
