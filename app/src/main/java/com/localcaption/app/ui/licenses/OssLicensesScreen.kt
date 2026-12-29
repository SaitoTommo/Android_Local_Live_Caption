@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.localcaption.app.ui.licenses

import androidx.compose.foundation.layout.FlowRow

import com.localcaption.app.R
import com.localcaption.app.localText
import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import com.localcaption.app.data.oss.OssComponent
import com.localcaption.app.data.oss.OssComponents

/**
 * User-visible open-source notices for components that are actually shipped, downloaded,
 * or ported into this app. The list lives in [OssComponents] so adding a dependency only
 * requires one data entry, not a new Composable.
 */
@Composable
fun OssLicensesScreen(onBack: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    var licenseDetail by remember { mutableStateOf<OssComponent?>(null) }

    fun open(url: String) {
        runCatching { uriHandler.openUri(url) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = localText(R.string.history_back),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.license_open_source_licenses),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.license_includes_third_party_components_bundled_downloaded_or),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "intro") {
                Text(
                    text = localText(R.string.license_the_app_code_is_licensed_under_apache) +
                        localText(R.string.license_each_component_has_its_own_license_tap) +
                        localText(R.string.license_proprietary_services_are_marked_separately),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            OssComponents.all.groupBy { it.category }.forEach { (category, components) ->
                item(key = "category-${category.name}") {
                    Text(
                        text = stringResource(category.titleRes),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                    )
                }
                items(components, key = { it.name }) { component ->
                    OssComponentCard(
                        component = component,
                        onOpenProject = { open(component.sourceUrl) },
                        onOpenLicense = {
                            open(component.licenseUrl ?: component.sourceUrl)
                        },
                        onShowLicenseText = if (component.licenseText != null) {
                            { licenseDetail = component }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }

    licenseDetail?.let { component ->
        AlertDialog(
            onDismissRequest = { licenseDetail = null },
            title = { Text(component.name) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = component.licenseLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = component.licenseText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                Button(onClick = { licenseDetail = null }) { Text(localText(R.string.history_close)) }
            },
        )
    }
}

@Composable
private fun OssComponentCard(
    component: OssComponent,
    onOpenProject: () -> Unit,
    onOpenLicense: () -> Unit,
    onShowLicenseText: (() -> Unit)?,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = component.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (component.closedSource) {
                    MetaTag(
                        text = stringResource(R.string.license_proprietary),
                        error = true,
                    )
                }
            }
            Text(
                text = component.purpose,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.license_license, component.licenseLabel),
                style = MaterialTheme.typography.labelSmall,
                color = if (component.closedSource) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            component.notice?.let { notice ->
                Text(
                    text = notice,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextButton(onClick = onOpenProject) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(stringResource(R.string.license_project), modifier = Modifier.padding(start = 4.dp))
                }
                TextButton(onClick = onOpenLicense) {
                    Text(if (component.closedSource) localText(R.string.license_terms) else localText(R.string.license_license_333))
                }
                onShowLicenseText?.let { show ->
                    TextButton(onClick = show) {
                        Text(stringResource(R.string.license_full_text))
                    }
                }
            }
        }
    }
}

@Composable
private fun MetaTag(text: String, error: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (error) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (error) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}
