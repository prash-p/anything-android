@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.prashp.anything.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prashp.anything.R
import io.github.prashp.anything.SearchUiState
import io.github.prashp.anything.Storage

/** What the screen of folders asks to be done. */
class FolderActions(
    val onBack: () -> Unit = {},
    /** Choose a folder to index. */
    val onAdd: () -> Unit = {},
    val onRemove: (String) -> Unit = {},
    val onNamesOnly: (String, Boolean) -> Unit = { _, _ -> },
    /** Choose a folder to leave out. */
    val onLeaveOut: () -> Unit = {},
    val onTakeBackIn: (String) -> Unit = {},
    val onPatterns: (List<String>) -> Unit = {},
    val onIndexHidden: (Boolean) -> Unit = {},
    val onReadsContents: (Boolean) -> Unit = {},
    val onReadsPictures: (Boolean) -> Unit = {},
)

/** What is indexed: the folders, what is left out of them, and how files are read. */
@Composable
fun FoldersScreen(state: SearchUiState, actions: FolderActions) {
    BackHandler(onBack = actions.onBack)
    val settings = state.settings
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.folders_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.Back, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().imePadding(), contentPadding = padding) {
            item { Section(R.string.folders_indexed, R.string.folders_add, actions.onAdd) }
            if (settings.roots.isEmpty()) item { Hint(R.string.folders_none) }
            items(settings.roots, key = { "root:$it" }) { root ->
                val namesOnly = root in settings.namesOnly
                FolderRow(
                    path = root,
                    note = when {
                        root in state.status.missingRoots -> stringResource(R.string.folders_missing)
                        namesOnly -> stringResource(R.string.folders_names_only)
                        else -> null
                    },
                    remove = R.string.folders_remove,
                    onRemove = { actions.onRemove(root) },
                    toggle = if (settings.readsContents) {
                        stringResource(if (namesOnly) R.string.folders_read_text else R.string.folders_names_only_do)
                    } else {
                        null
                    },
                    onToggle = { actions.onNamesOnly(root, !namesOnly) },
                )
            }

            item { Section(R.string.folders_left_out, R.string.folders_add, actions.onLeaveOut) }
            if (settings.excludedFolders.isEmpty()) item { Hint(R.string.folders_left_out_none) }
            items(settings.excludedFolders, key = { "out:$it" }) { folder ->
                FolderRow(
                    path = folder,
                    note = null,
                    remove = R.string.folders_take_back_in,
                    onRemove = { actions.onTakeBackIn(folder) },
                )
            }

            item { Section(R.string.folders_patterns) }
            item { Hint(R.string.folders_patterns_hint) }
            items(settings.excludePatterns, key = { "pattern:$it" }) { pattern ->
                PatternRow(pattern, onRemove = { actions.onPatterns(settings.excludePatterns - pattern) })
            }
            item {
                AddPattern(onAdd = { pattern ->
                    if (pattern !in settings.excludePatterns) actions.onPatterns(settings.excludePatterns + pattern)
                })
            }

            item { Section(R.string.folders_how) }
            item {
                Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                    Toggle(
                        R.string.index_reads_contents,
                        R.string.index_reads_contents_hint,
                        settings.readsContents,
                        actions.onReadsContents,
                    )
                    if (settings.readsContents) {
                        Toggle(
                            R.string.index_reads_pictures,
                            R.string.index_reads_pictures_hint,
                            settings.readsPictures,
                            actions.onReadsPictures,
                        )
                    }
                    Toggle(
                        R.string.index_hidden,
                        R.string.index_hidden_hint,
                        settings.indexHidden,
                        actions.onIndexHidden,
                    )
                }
            }
            item { Spacer(Modifier.heightIn(min = 24.dp)) }
        }
    }
}

@Composable
private fun Section(title: Int, action: Int? = null, onAction: () -> Unit = {}) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        if (action != null) {
            TextButton(onClick = onAction) {
                Icon(Icons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(action))
            }
        }
    }
}

@Composable
private fun Hint(text: Int) {
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
}

@Composable
private fun FolderRow(
    path: String,
    note: String?,
    remove: Int,
    onRemove: () -> Unit,
    toggle: String? = null,
    onToggle: () -> Unit = {},
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = Storage.displayPath(path),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.StartEllipsis,
            )
            if (note != null) {
                Text(text = note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (toggle != null) TextButton(onClick = onToggle) { Text(toggle) }
        IconButton(onClick = onRemove) {
            Icon(Icons.Clear, contentDescription = stringResource(remove), modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun PatternRow(pattern: String, onRemove: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = pattern,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
        )
        IconButton(onClick = onRemove) {
            Icon(Icons.Clear, contentDescription = stringResource(R.string.folders_pattern_remove), modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun AddPattern(onAdd: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val add = {
        val pattern = text.trim()
        if (pattern.isNotEmpty()) onAdd(pattern)
        text = ""
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.weight(1f),
            singleLine = true,
            placeholder = { Text(stringResource(R.string.folders_pattern_example)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onDone = { add() }),
        )
        TextButton(onClick = add, enabled = text.isNotBlank()) { Text(stringResource(R.string.folders_add)) }
    }
}

/** A folder in the list of [FolderPicker]. */
data class PickerFolder(val path: String, val name: String)

/**
 * Choose a folder by walking to it. The app may read every folder, so it
 * lists them itself: what the system's own chooser hands out is not a
 * path, and paths are what the engine indexes.
 *
 * @param list the folders in a folder; with null, the places to start
 *   from (the storage of the device, a memory card).
 */
@Composable
fun FolderPicker(
    title: String,
    list: (String?) -> List<PickerFolder>,
    onChoose: (String) -> Unit,
    onCancel: () -> Unit,
    start: String? = null,
    choose: Int = R.string.picker_choose,
) {
    val starts = remember { list(null) }
    // With one place to start from there is nothing to choose there.
    var at by rememberSaveable { mutableStateOf(start ?: starts.singleOrNull()?.path) }
    val isStart = at == null || starts.any { it.path == at }
    val up: () -> Unit = {
        val here = at
        when {
            here == null || (isStart && starts.size == 1) -> onCancel()
            isStart -> at = null
            else -> at = here.substringBeforeLast('/')
        }
    }
    BackHandler(onBack = up)
    val folders = remember(at) { list(at) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(text = title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = at?.let(Storage::displayPath) ?: stringResource(R.string.picker_places),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.StartEllipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Clear, contentDescription = stringResource(R.string.picker_cancel))
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.picker_cancel)) }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { at?.let(onChoose) }, enabled = at != null) {
                        Text(stringResource(choose))
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = padding) {
            if (at != null && !(isStart && starts.size == 1)) {
                item(key = "up") {
                    PickerRow(stringResource(R.string.picker_up), up = true, onClick = up)
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
            if (folders.isEmpty()) {
                item(key = "empty") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.picker_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            items(folders, key = { it.path }) { folder ->
                PickerRow(folder.name, up = false, onClick = { at = folder.path })
            }
        }
    }
}

@Composable
private fun PickerRow(name: String, up: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(PaddingValues(horizontal = 20.dp, vertical = 14.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (up) Icons.Up else Icons.Folder,
            contentDescription = null,
            tint = if (up) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(16.dp))
        Text(text = name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
    }
}
