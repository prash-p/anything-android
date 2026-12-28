@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.prashp.anything.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prashp.anything.R
import io.github.prashp.anything.Storage
import io.github.prashp.anything.engine.BinItem
import io.github.prashp.anything.engine.Engine

/** What was deleted: to be put back, or deleted for good. [items] is null until it has been looked at. */
@Composable
fun BinScreen(
    items: List<BinItem>?,
    now: Long,
    onRestore: (List<BinItem>) -> Unit,
    onDeleteForGood: (List<BinItem>) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    // What is about to be deleted for good, if the user means it.
    var asksAbout by remember { mutableStateOf<List<BinItem>?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.bin_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Back, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    if (!items.isNullOrEmpty()) {
                        TextButton(onClick = { asksAbout = items }) { Text(stringResource(R.string.bin_empty)) }
                    }
                },
            )
        },
    ) { padding ->
        when {
            items == null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            items.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.bin_nothing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = padding) {
                item(key = "hint") {
                    Text(
                        text = stringResource(R.string.bin_hint, Engine.BIN_DAYS),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
                items(items, key = { it.id }) { item ->
                    BinRow(
                        item = item,
                        now = now,
                        onRestore = { onRestore(listOf(item)) },
                        onDelete = { asksAbout = listOf(item) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
    asksAbout?.let { doomed ->
        AlertDialog(
            onDismissRequest = { asksAbout = null },
            title = {
                Text(
                    doomed.singleOrNull()?.let { stringResource(R.string.bin_delete_one, it.name) }
                        ?: pluralStringResource(R.plurals.bin_delete, doomed.size, doomed.size),
                )
            },
            text = { Text(stringResource(R.string.bin_delete_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    asksAbout = null
                    onDeleteForGood(doomed)
                }) { Text(stringResource(R.string.bin_delete_for_good), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { asksAbout = null }) { Text(stringResource(R.string.picker_cancel)) } },
        )
    }
}

/** For how many more days something stays in the bin. */
internal fun daysLeft(deleted: Long, now: Long): Int =
    (Engine.BIN_DAYS - (now - deleted) / 86_400).toInt().coerceIn(0, Engine.BIN_DAYS)

@Composable
private fun BinRow(item: BinItem, now: Long, onRestore: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (item.isDir) Icons.Folder else Icons.File,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Text(
                text = Storage.displayPath(item.dir),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.StartEllipsis,
            )
            val stays = item.deleted?.let { daysLeft(it, now) }
            val notes = listOfNotNull(
                if (item.isDir) null else Format.size(item.size),
                stays?.let { pluralStringResource(R.plurals.bin_days_left, it, it) },
            )
            if (notes.isNotEmpty()) {
                Text(
                    text = notes.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onRestore) {
            Icon(Icons.Restore, contentDescription = stringResource(R.string.bin_restore, item.name))
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Clear, contentDescription = stringResource(R.string.bin_delete_this, item.name))
        }
    }
}
