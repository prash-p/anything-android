@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.prashp.anything.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prashp.anything.R
import io.github.prashp.anything.SearchUiState
import io.github.prashp.anything.Storage
import io.github.prashp.anything.engine.SearchResult

/** What can be done with a result that was pressed for long. */
@Composable
fun ResultSheet(
    result: SearchResult,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onShowFolder: () -> Unit,
    onShowText: () -> Unit,
    onCopyPath: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Column(modifier = Modifier.padding(horizontal = 24.dp)) {
                Text(
                    text = result.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = Storage.displayPath(result.dir),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            SheetAction(R.string.action_open, onOpen)
            if (!result.isDir) {
                SheetAction(R.string.action_share, onShare)
                SheetAction(R.string.action_show_folder, onShowFolder)
                SheetAction(R.string.action_show_text, onShowText)
            }
            SheetAction(R.string.action_copy_path, onCopyPath)
        }
    }
}

@Composable
private fun SheetAction(label: Int, onClick: () -> Unit) {
    Text(
        text = stringResource(label),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
    )
}

/** What is in the index, which folders it is of, and whether files are read. */
@Composable
fun IndexSheet(
    state: SearchUiState,
    version: String,
    onDismiss: () -> Unit,
    onReadsContents: (Boolean) -> Unit,
    onRescan: () -> Unit,
) {
    val status = state.status
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 20.dp),
        ) {
            Text(text = stringResource(R.string.index_title), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            Fact(R.string.index_entries, Format.count(status.entries))
            val readable = status.contentIndexed + status.contentPending
            Fact(
                R.string.index_text_read,
                stringResource(R.string.index_text_read_value, Format.count(status.contentIndexed), Format.count(readable)),
            )
            if (status.contentFailed > 0) Fact(R.string.index_unreadable, Format.count(status.contentFailed))
            Fact(R.string.index_size, Format.size(status.indexBytes))
            status.indexError?.let {
                Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.index_folders),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(4.dp))
            for (root in state.roots) {
                val missing = root in status.missingRoots
                Text(
                    text = Storage.displayPath(root) +
                        if (missing) " (" + stringResource(R.string.index_missing) + ")" else "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (missing) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.index_reads_contents),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.index_reads_contents_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = state.readsContents, onCheckedChange = onReadsContents)
            }

            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onRescan) { Text(stringResource(R.string.menu_rescan)) }
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.index_version, version),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Fact(label: Int, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}
