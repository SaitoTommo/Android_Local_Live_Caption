package com.localcaption.app.ui.common

import com.localcaption.app.R
import com.localcaption.app.localText
import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localcaption.app.data.model.TranslationLanguage
import com.localcaption.app.translate.TranslationBackendId

/**
 * Shared translation control bar for the live screen and history detail.
 *
 * The switch is disabled until the selected backend is actually ready, matching the rule that a
 * missing language pack/model must be downloaded explicitly from the translation tab.
 */
@Composable
fun TranslationControlBar(
    enabled: Boolean,
    ready: Boolean,
    target: TranslationLanguage,
    sourceLabel: String?,
    statusText: String?,
    onEnabledChange: (Boolean) -> Unit,
    onTargetChange: (TranslationLanguage) -> Unit,
    onOpenTranslation: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = localText(R.string.service_live_translation),
    actionLabel: String? = null,
    actionEnabled: Boolean = true,
    onAction: (() -> Unit)? = null,
    actionProgress: Float? = null,
    backend: TranslationBackendId? = null,
    onBackendChange: ((TranslationBackendId) -> Unit)? = null,
    embedded: Boolean = false,
) {
    var targetMenu by remember { mutableStateOf(false) }
    var backendMenu by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = if (embedded) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp),
        color = if (embedded) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                )
                Switch(
                    checked = enabled,
                    onCheckedChange = { checked ->
                        if (checked && !ready) {
                            onOpenTranslation()
                        } else {
                            onEnabledChange(checked)
                        }
                    },
                    enabled = true,
                )
                Box {
                    AssistChip(
                        onClick = { targetMenu = true },
                        label = { Text(target.displayName) },
                    )
                    DropdownMenu(
                        expanded = targetMenu,
                        onDismissRequest = { targetMenu = false },
                    ) {
                        TranslationLanguage.targets.forEach { language ->
                            DropdownMenuItem(
                                text = { Text(language.displayName) },
                                onClick = {
                                    targetMenu = false
                                    onTargetChange(language)
                                },
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (backend != null && onBackendChange != null) {
                    Box {
                        AssistChip(
                            onClick = { backendMenu = true },
                            label = { Text(backend.label) },
                        )
                        DropdownMenu(
                            expanded = backendMenu,
                            onDismissRequest = { backendMenu = false },
                        ) {
                            TranslationBackendId.entries.forEach { item ->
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
                Text(
                    text = when {
                        !ready -> statusText ?: localText(R.string.engine_translation_unavailable)
                        sourceLabel != null -> "${sourceLabel} → ${target.displayName}"
                        else -> localText(R.string.service_auto, target.displayName)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ready) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!ready) {
                    TextButton(onClick = onOpenTranslation) {
                        Text(stringResource(R.string.engine_set_up))
                    }
                }
                if (actionLabel != null && onAction != null) {
                    TextButton(onClick = onAction, enabled = actionEnabled) {
                        Text(actionLabel)
                    }
                }
            }
            if (actionProgress != null) {
                LinearProgressIndicator(
                    progress = { actionProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                )
            }
            statusText?.takeIf { ready && it.isNotBlank() }?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
