@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.prashp.anything.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.prashp.anything.Order
import io.github.prashp.anything.R
import io.github.prashp.anything.SearchUiState
import io.github.prashp.anything.engine.MovePlan
import io.github.prashp.anything.engine.SearchMode
import io.github.prashp.anything.engine.TakenAnswer

/** What the sheet of search options asks to be done. */
class OptionsActions(
    val onMode: (SearchMode) -> Unit = {},
    val onMatchCase: (Boolean) -> Unit = {},
    val onWholeWord: (Boolean) -> Unit = {},
    val onRegex: (Boolean) -> Unit = {},
    val onOrder: (Order) -> Unit = {},
)

/** How the search is meant, and the order of its results. */
@Composable
fun OptionsSheet(state: SearchUiState, actions: OptionsActions, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) { OptionsContent(state, actions) }
}

/** What the sheet shows; by itself so that it can be drawn without a sheet. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OptionsContent(state: SearchUiState, actions: OptionsActions) {
    Column(
        modifier = Modifier
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, bottom = 20.dp),
    ) {
        Label(R.string.options_search_in)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((mode, label) in listOf(
                SearchMode.ALL to R.string.mode_all,
                SearchMode.NAMES to R.string.mode_names,
                SearchMode.CONTENTS to R.string.mode_contents,
            )) {
                FilterChip(selected = state.mode == mode, onClick = { actions.onMode(mode) }, label = { Text(stringResource(label)) })
            }
        }
        Spacer(Modifier.height(8.dp))
        Toggle(R.string.option_case, R.string.option_case_hint, state.matchCase, actions.onMatchCase)
        Toggle(R.string.option_words, R.string.option_words_hint, state.wholeWord, actions.onWholeWord)
        Toggle(R.string.option_regex, R.string.option_regex_hint, state.regex, actions.onRegex)
        Spacer(Modifier.height(12.dp))
        Label(R.string.order_title)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (order in Order.entries) {
                FilterChip(selected = state.order == order, onClick = { actions.onOrder(order) }, label = { Text(stringResource(order.label)) })
            }
        }
    }
}

@Composable
private fun Label(text: Int) {
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(vertical = 6.dp),
    )
}

/** A switch with what it does and a line that says more. */
@Composable
fun Toggle(label: Int, hint: Int?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
            Text(text = stringResource(label), style = MaterialTheme.typography.bodyLarge)
            if (hint != null) {
                Text(
                    text = stringResource(hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Asks for the new name of a file or a folder. */
@Composable
fun RenameDialog(name: String, onRename: (String) -> Unit, onDismiss: () -> Unit) {
    // The name without its extension is selected: that is what is mostly changed.
    val stem = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    var value by remember { mutableStateOf(TextFieldValue(name, TextRange(0, stem))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val changed = value.text.trim().let { it.isNotEmpty() && it != name }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_rename)) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onDone = { if (changed) onRename(value.text) }),
            )
        },
        confirmButton = {
            TextButton(onClick = { onRename(value.text) }, enabled = changed) {
                Text(stringResource(R.string.action_rename))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.picker_cancel)) } },
    )
}

/** Names are taken in the folder that files are moved to: what is to be done about them? */
@Composable
fun TakenDialog(plan: MovePlan, onAnswer: (TakenAnswer?) -> Unit) {
    val taken = plan.taken
    AlertDialog(
        onDismissRequest = { onAnswer(null) },
        title = { Text(pluralStringResource(R.plurals.taken_title, taken.size, taken.size)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val names = taken.take(TAKEN_SHOWN).joinToString("\n") { it.name }
                val more = taken.size - TAKEN_SHOWN
                Text(if (more > 0) names + "\n" + pluralStringResource(R.plurals.taken_more, more, more) else names)
                Spacer(Modifier.height(12.dp))
                val answers = buildList {
                    add(TakenAnswer.KEEP_BOTH to R.string.taken_keep_both)
                    add(TakenAnswer.REPLACE to R.string.taken_replace)
                    // With no others to move, that would be to cancel.
                    if (plan.count > taken.size) add(TakenAnswer.SKIP to R.string.taken_skip)
                }
                for ((answer, label) in answers) {
                    TextButton(onClick = { onAnswer(answer) }, modifier = Modifier.fillMaxWidth()) {
                        Text(text = stringResource(label), modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onAnswer(null) }) { Text(stringResource(R.string.picker_cancel)) } },
    )
}

/** So many names that are taken are listed; of the others, how many they are. */
private const val TAKEN_SHOWN = 5

/** What is in the index. */
@Composable
fun IndexSheet(state: SearchUiState, version: String, onDismiss: () -> Unit, onFolders: () -> Unit, onRescan: () -> Unit) {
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
            if (state.settings.readsContents && state.settings.readsPictures) {
                Fact(
                    R.string.index_pictures,
                    when {
                        status.ocrReader == null -> stringResource(R.string.index_pictures_nobody)
                        status.ocrWaiting > 0 ->
                            stringResource(R.string.index_pictures_waiting, Format.count(status.ocrWaiting))
                        else -> stringResource(R.string.index_pictures_read)
                    },
                )
            }
            Fact(R.string.index_size, Format.size(status.indexBytes))
            Fact(
                R.string.index_watch,
                stringResource(
                    when (status.watch) {
                        "active" -> R.string.index_watch_active
                        "limited" -> R.string.index_watch_limited
                        else -> R.string.index_watch_off
                    },
                ),
            )
            if (!status.readsApart) {
                Text(
                    text = stringResource(R.string.index_reads_inside),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
            }
            status.indexError?.let {
                Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onRescan) { Text(stringResource(R.string.menu_rescan)) }
                OutlinedButton(onClick = onFolders) { Text(stringResource(R.string.menu_folders)) }
            }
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
