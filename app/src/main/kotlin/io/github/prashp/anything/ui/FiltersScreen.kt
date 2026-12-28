@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.prashp.anything.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prashp.anything.R
import io.github.prashp.anything.engine.Filter
import kotlinx.coroutines.delay

/**
 * The filters under the search box, to be changed: each is a name and a
 * piece of the search language that narrows a search down.
 *
 * @param query what is in the search box: a filter that is added begins as
 *   that.
 * @param problems what the search language does not understand of a search.
 * @param onChange the list as it is to be; and, if one was given another
 *   name, that before and after.
 */
@Composable
fun FiltersScreen(
    filters: List<Filter>,
    query: String,
    standard: () -> List<Filter>,
    problems: (String) -> List<String>,
    onChange: (List<Filter>, Pair<String, String>?) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    // The one that is being changed, by its place in the list; one after the last is new.
    var edited by rememberSaveable { mutableStateOf<Int?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.filters_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Back, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    TextButton(onClick = { edited = filters.size }) { Text(stringResource(R.string.folders_add)) }
                },
            )
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = padding) {
            item(key = "\nhint") {
                Text(
                    text = stringResource(R.string.filters_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            itemsIndexed(filters, key = { _, filter -> filter.name }) { index, filter ->
                FilterRow(
                    filter = filter,
                    first = index == 0,
                    last = index == filters.lastIndex,
                    onEdit = { edited = index },
                    onMove = { by ->
                        val moved = filters.toMutableList()
                        moved.add(index + by, moved.removeAt(index))
                        onChange(moved, null)
                    },
                    modifier = Modifier.animateItem(),
                )
            }
            item(key = "\nstandard") {
                TextButton(onClick = { onChange(standard(), null) }, modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp)) {
                    Text(stringResource(R.string.filters_standard))
                }
            }
        }
    }
    edited?.let { index ->
        val filter = filters.getOrNull(index)
        FilterDialog(
            filter = filter,
            search = query,
            others = filters.filterIndexed { at, _ -> at != index }.map { it.name },
            problems = problems,
            onKeep = { kept ->
                edited = null
                onChange(
                    if (filter == null) filters + kept else filters.mapIndexed { at, old -> if (at == index) kept else old },
                    filter?.takeIf { it.name != kept.name }?.let { it.name to kept.name },
                )
            },
            onRemove = {
                edited = null
                onChange(filters.filterIndexed { at, _ -> at != index }, null)
            },
            onDismiss = { edited = null },
        )
    }
}

@Composable
private fun FilterRow(
    filter: Filter,
    first: Boolean,
    last: Boolean,
    onEdit: () -> Unit,
    onMove: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().clickable(onClick = onEdit).padding(start = 20.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = filter.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = filter.search,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            filter.problems.firstOrNull()?.let {
                Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
        IconButton(onClick = { onMove(-1) }, enabled = !first) {
            Icon(Icons.Up, contentDescription = stringResource(R.string.filter_up, filter.name))
        }
        IconButton(onClick = { onMove(1) }, enabled = !last) {
            Icon(Icons.Down, contentDescription = stringResource(R.string.filter_down, filter.name))
        }
    }
}

/** Asks for the name of a filter and what it lets through. [filter] is null for a new one. */
@Composable
fun FilterDialog(
    filter: Filter?,
    search: String,
    others: List<String>,
    problems: (String) -> List<String>,
    onKeep: (Filter) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(filter?.name.orEmpty()) }
    var text by rememberSaveable { mutableStateOf(filter?.search ?: search.trim()) }
    var wrong by rememberSaveable { mutableStateOf(filter?.problems.orEmpty()) }
    // What is wrong with it is said when typing pauses, not at every letter on the way.
    LaunchedEffect(text) {
        delay(400)
        wrong = problems(text)
    }
    val taken = others.any { it.equals(name.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (filter == null) R.string.filter_new else R.string.filter_change)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.filter_name)) },
                    isError = taken,
                    supportingText = if (taken) {
                        { Text(stringResource(R.string.filter_taken)) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.filter_search)) },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    placeholder = { Text("ext:pdf modified:1y") },
                    isError = wrong.isNotEmpty(),
                    supportingText = { Text(wrong.firstOrNull() ?: stringResource(R.string.filter_search_hint)) },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (filter != null) {
                    TextButton(onClick = onRemove) {
                        Text(stringResource(R.string.filter_remove), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onKeep(Filter(name.trim(), text.trim())) },
                enabled = name.isNotBlank() && text.isNotBlank() && !taken,
            ) { Text(stringResource(R.string.filter_keep)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.picker_cancel)) } },
    )
}
