package com.localcaption.app.ui.history

import com.localcaption.app.R
import com.localcaption.app.localText

import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.localcaption.app.data.db.SessionEntity
import com.localcaption.app.export.ExportHelper
import com.localcaption.app.export.ShareFormat
import com.localcaption.app.ui.common.rememberAppContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun HistoryShareButton(
    sessions: List<SessionEntity>,
    onError: (String) -> Unit,
    onBusy: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val app = rememberAppContainer()
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    fun share(format: ShareFormat) {
        expanded = false
        if (busy || sessions.isEmpty()) return
        scope.launch {
            busy = true
            onBusy(true)
            try {
                val intent = withContext(Dispatchers.IO) {
                    ExportHelper.createShareIntent(
                        context, sessions, format, app.transcriptionRepository,
                        app.settingsRepository.settings.first(),
                    )
                }
                context.startActivity(Intent.createChooser(intent, localText(R.string.history_share, format.label)))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                onError(localText(R.string.history_could_not_share, failure.message ?: localText(R.string.unknown_error)))
            } finally {
                busy = false
                onBusy(false)
            }
        }
    }

    Box {
        IconButton(enabled = sessions.isNotEmpty() && !busy, onClick = { expanded = true }) {
            Icon(Icons.Filled.Share, contentDescription = localText(R.string.history_share_307))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            ShareFormat.entries.forEach { format ->
                val icon = when (format) {
                    ShareFormat.TXT -> Icons.Filled.Description
                    ShareFormat.SRT -> Icons.Filled.Subtitles
                    ShareFormat.WAV -> Icons.Filled.Mic
                }
                DropdownMenuItem(
                    text = { Text(format.label) },
                    leadingIcon = { Icon(icon, contentDescription = null) },
                    onClick = { share(format) },
                )
            }
        }
    }
}
