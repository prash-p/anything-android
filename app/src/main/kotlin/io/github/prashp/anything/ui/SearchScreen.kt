@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package io.github.prashp.anything.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.prashp.anything.KeptSearch
import io.github.prashp.anything.Order
import io.github.prashp.anything.R
import io.github.prashp.anything.Results
import io.github.prashp.anything.SearchUiState
import io.github.prashp.anything.Storage
import io.github.prashp.anything.Undo
import io.github.prashp.anything.IndexingService
import io.github.prashp.anything.engine.Filter
import io.github.prashp.anything.engine.MoveProgress
import io.github.prashp.anything.engine.SearchMode
import io.github.prashp.anything.engine.SearchResult
import io.github.prashp.anything.engine.Suggestion
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

/** What the search screen asks to be done. */
class SearchActions(
    val onQuery: (String) -> Unit = {},
    /** Search for this as if it had been typed. */
    val onPutQuery: (String) -> Unit = {},
    /** Narrow the search down with the filter of this name; with none, if it is empty. */
    val onFilter: (String) -> Unit = {},
    val onShowFilters: () -> Unit = {},
    /** The cursor is in the search box, as was asked for. */
    val onTyping: () -> Unit = {},
    val onLoadMore: () -> Unit = {},
    val onOpen: (SearchResult) -> Unit = {},
    // Searches to come back to
    val onToggleSaved: () -> Unit = {},
    val onComeBackTo: (KeptSearch) -> Unit = {},
    val onUnsave: (KeptSearch) -> Unit = {},
    val onForget: (KeptSearch) -> Unit = {},
    val onForgetRecent: () -> Unit = {},
    // Selected results
    val onToggleSelected: (SearchResult) -> Unit = {},
    val onClearSelection: () -> Unit = {},
    val onSelectAll: () -> Unit = {},
    val onShareSelected: () -> Unit = {},
    val onDeleteSelected: () -> Unit = {},
    val onMoveSelected: () -> Unit = {},
    val onCopyPaths: () -> Unit = {},
    val onShowFolder: (SearchResult) -> Unit = {},
    val onSearchInFolder: (SearchResult) -> Unit = {},
    val onLook: (SearchResult) -> Unit = {},
    val onRename: (SearchResult) -> Unit = {},
    // What was done with files
    val onStopMoving: () -> Unit = {},
    val onUndo: () -> Unit = {},
    val onDismissUndo: () -> Unit = {},
    // The menu
    val onShowOptions: () -> Unit = {},
    val onShowFolders: () -> Unit = {},
    val onShowBin: () -> Unit = {},
    val onShowIndex: () -> Unit = {},
    val onShowHelp: () -> Unit = {},
    val onRescan: () -> Unit = {},
)

/** How many recent searches are listed under an empty search box. */
private const val RECENT_SHOWN = 6

/** The search box, the kinds of file to choose from, and the results. */
@Composable
fun SearchScreen(state: SearchUiState, actions: SearchActions) {
    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.background)
                    .windowInsetsPadding(WindowInsets.statusBars),
            ) {
                if (state.selected.isEmpty()) SearchBox(state, actions) else SelectionBar(state, actions)
                Filters(state.filters, state.filter, actions)
                Summary(state)
                if (state.status.busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
                } else {
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
        },
        bottomBar = {
            when {
                state.moving != null -> MovingBar(state.moving, actions.onStopMoving)
                state.undo != null -> UndoBar(state.undo, actions.onUndo, actions.onDismissUndo)
            }
        },
    ) { padding ->
        val results = state.results
        // Under an empty search box: the searches to come back to.
        val comesBack = state.query.isBlank() && state.selected.isEmpty() &&
            (state.saved.isNotEmpty() || state.recent.isNotEmpty())
        when {
            results == null -> Unit
            results.rows.isEmpty() && !comesBack && state.suggestion == null ->
                Nothing(state, Modifier.padding(padding).imePadding())
            else -> ResultList(state, results, comesBack, actions, padding)
        }
    }
}

@Composable
private fun SearchBox(state: SearchUiState, actions: SearchActions) {
    val keyboard = LocalSoftwareKeyboardController.current
    var menu by remember { mutableStateOf(false) }
    // What is typed is the field's own; every change of it is a search.
    val field = rememberTextFieldState(state.query)
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.collect { actions.onQuery(it) }
    }
    // A search that was not typed (a suggestion, a recent one) is put into the box.
    LaunchedEffect(state.queryVersion) {
        if (field.text.toString() != state.query) field.setTextAndPlaceCursorAtEnd(state.query)
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(state.typeOn) {
        if (state.typeOn) {
            focus.requestFocus()
            keyboard?.show()
            actions.onTyping()
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(modifier = Modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(16.dp))
            Icon(Icons.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (field.text.isEmpty()) {
                    Text(
                        text = stringResource(R.string.search_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    state = field,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
                    onKeyboardAction = { keyboard?.hide() },
                )
            }
            if (field.text.isNotBlank()) {
                IconButton(onClick = actions.onToggleSaved) {
                    Icon(
                        imageVector = if (state.isSaved) Icons.Star else Icons.StarOutline,
                        contentDescription = stringResource(if (state.isSaved) R.string.unsave_search else R.string.save_search),
                        tint = if (state.isSaved) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (field.text.isNotEmpty()) {
                IconButton(onClick = { field.clearText() }) {
                    Icon(Icons.Clear, contentDescription = stringResource(R.string.clear))
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.More, contentDescription = stringResource(R.string.more))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    for ((label, action) in listOf(
                        R.string.menu_options to actions.onShowOptions,
                        R.string.menu_filters to actions.onShowFilters,
                        R.string.menu_folders to actions.onShowFolders,
                        R.string.menu_bin to actions.onShowBin,
                        R.string.menu_index to actions.onShowIndex,
                        R.string.menu_help to actions.onShowHelp,
                        R.string.menu_rescan to actions.onRescan,
                    )) {
                        DropdownMenuItem(
                            text = { Text(stringResource(label)) },
                            onClick = {
                                menu = false
                                action()
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
        }
    }
}

/** In place of the search box while results are selected: how many, and what to do with them. */
@Composable
private fun SelectionBar(state: SearchUiState, actions: SearchActions) {
    var menu by remember { mutableStateOf(false) }
    val only = state.selected.values.singleOrNull()
    Surface(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(modifier = Modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = actions.onClearSelection) {
                Icon(Icons.Clear, contentDescription = stringResource(R.string.selection_end))
            }
            Text(
                text = pluralStringResource(R.plurals.selected, state.selected.size, state.selected.size),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            if (only != null && !only.isDir) {
                IconButton(onClick = { actions.onLook(only) }) {
                    Icon(Icons.Eye, contentDescription = stringResource(R.string.action_look))
                }
            }
            if (state.selected.values.any { !it.isDir }) {
                IconButton(onClick = actions.onShareSelected) {
                    Icon(Icons.Share, contentDescription = stringResource(R.string.action_share))
                }
            }
            IconButton(onClick = actions.onDeleteSelected) {
                Icon(Icons.Delete, contentDescription = stringResource(R.string.action_delete))
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.More, contentDescription = stringResource(R.string.more))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    val items = buildList {
                        if (only != null) {
                            add(R.string.action_show_folder to { actions.onShowFolder(only) })
                            add(
                                (if (only.isDir) R.string.action_search_in else R.string.action_search_beside) to
                                    { actions.onSearchInFolder(only) },
                            )
                            add(R.string.action_rename to { actions.onRename(only) })
                        }
                        add(R.string.action_move to actions.onMoveSelected)
                        add(
                            (if (only != null) R.string.action_copy_path else R.string.action_copy_paths) to actions.onCopyPaths,
                        )
                        add(R.string.action_select_all to actions.onSelectAll)
                    }
                    for ((label, action) in items) {
                        DropdownMenuItem(
                            text = { Text(stringResource(label)) },
                            onClick = {
                                menu = false
                                action()
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
        }
    }
}

/** The filters to narrow a search down with, and the way to change them. */
@Composable
private fun Filters(filters: List<Filter>, chosen: String, actions: SearchActions) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "") {
            FilterChip(
                selected = chosen.isEmpty(),
                onClick = { actions.onFilter("") },
                label = { Text(stringResource(R.string.filter_all)) },
            )
        }
        items(filters, key = { it.name }) { filter ->
            // Touched again, the one that is chosen lets go.
            FilterChip(
                selected = filter.name == chosen,
                onClick = { actions.onFilter(if (filter.name == chosen) "" else filter.name) },
                label = { Text(filter.name) },
            )
        }
        item(key = "\nedit") {
            IconButton(onClick = actions.onShowFilters) {
                Icon(
                    imageVector = Icons.Edit,
                    contentDescription = stringResource(R.string.filters_edit),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** How far a move has come, and the way to stop it. */
@Composable
private fun MovingBar(moving: MoveProgress, onStop: () -> Unit) = Bar {
    Text(
        text = IndexingService.movingText(LocalContext.current, moving),
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f).padding(vertical = 12.dp),
    )
    TextButton(onClick = onStop, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.inversePrimary)) {
        Text(stringResource(R.string.moving_stop))
    }
}

/** What was done last, and the offer to take it back. */
@Composable
private fun UndoBar(undo: Undo, onUndo: () -> Unit, onDismiss: () -> Unit) = Bar {
    Text(
        text = undo.said,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 4,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f).padding(vertical = 12.dp),
    )
    TextButton(onClick = onUndo, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.inversePrimary)) {
        Text(stringResource(R.string.undo))
    }
    IconButton(onClick = onDismiss) {
        Icon(Icons.Clear, contentDescription = stringResource(R.string.undo_dismiss), modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Bar(content: @Composable RowScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(12.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** How a search is meant where that is not the usual way: "names only · match case". */
@Composable
private fun manner(state: SearchUiState): String = buildList {
    when (state.mode) {
        SearchMode.NAMES -> add(stringResource(R.string.manner_names))
        SearchMode.CONTENTS -> add(stringResource(R.string.manner_contents))
        SearchMode.ALL -> Unit
    }
    if (state.matchCase) add(stringResource(R.string.manner_case))
    if (state.wholeWord) add(stringResource(R.string.manner_words))
    if (state.regex) add(stringResource(R.string.manner_regex))
}.joinToString(" · ")

/** One line that says what the list below is, or what the engine is doing. */
@Composable
private fun Summary(state: SearchUiState) {
    val results = state.results
    val status = state.status
    val text = when {
        results != null && results.corrections.isNotEmpty() -> {
            val first = results.corrections.first()
            if (first.inside) {
                stringResource(R.string.corrected_inside, first.typed)
            } else {
                stringResource(R.string.corrected, first.typed, first.used.joinToString(", "))
            }
        }
        results != null && results.warnings.isNotEmpty() -> results.warnings.first()
        results != null && results.request.text.isNotBlank() -> pluralStringResource(
            R.plurals.summary_results,
            results.total,
            Format.count(results.total),
            Format.elapsed(results.elapsedMicros),
        )
        // The first time through the folders; afterwards the files are all there already.
        status.scanning != null && !status.catchingUp ->
            stringResource(R.string.status_scanning, Format.count(status.scannedEntries))
        status.busy && status.contentPending > 0 ->
            stringResource(R.string.status_reading, Format.count(status.contentPending))
        status.busy && status.ocrWaiting > 0 ->
            stringResource(R.string.status_reading_pictures, Format.count(status.ocrWaiting))
        results != null -> pluralStringResource(R.plurals.summary_all, results.total, Format.count(results.total))
        else -> ""
    }
    val manner = manner(state)
    Text(
        text = if (manner.isEmpty() || text.isEmpty()) text + manner else "$text · $manner",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
    )
}

@Composable
private fun ResultList(
    state: SearchUiState,
    results: Results,
    comesBack: Boolean,
    actions: SearchActions,
    padding: PaddingValues,
) {
    val list = rememberLazyListState()
    // Another search begins at its beginning.
    LaunchedEffect(results.request) { list.scrollToItem(0) }
    // Near the end of what is there, the results that follow are fetched.
    LaunchedEffect(list, results.rows.size, results.total) {
        snapshotFlow {
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= list.layoutInfo.totalItemsCount - 15
        }
            .distinctUntilChanged()
            .filter { it && !results.complete }
            .collect { actions.onLoadMore() }
    }
    val dark = isSystemInDarkTheme()
    val choosing = state.selected.isNotEmpty()
    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = padding,
    ) {
        if (comesBack) {
            if (state.saved.isNotEmpty()) {
                item(key = "saved") { Heading(stringResource(R.string.saved_searches)) }
                items(state.saved, key = { "saved:$it" }) { search ->
                    KeptRow(search, saved = true, onClick = { actions.onComeBackTo(search) }, onEnd = { actions.onUnsave(search) })
                }
            }
            if (state.recent.isNotEmpty()) {
                item(key = "recent") {
                    Heading(
                        stringResource(R.string.recent_searches),
                        action = stringResource(R.string.recent_clear),
                        onAction = actions.onForgetRecent,
                    )
                }
                items(state.recent.take(RECENT_SHOWN), key = { "recent:$it" }) { search ->
                    KeptRow(search, saved = false, onClick = { actions.onComeBackTo(search) }, onEnd = { actions.onForget(search) })
                }
            }
            if (results.rows.isNotEmpty()) {
                item(key = "files") { Heading(stringResource(R.string.summary_recent)) }
            }
        }
        state.suggestion?.let { suggestion ->
            item(key = "suggestion") { SuggestionRow(suggestion, onClick = { actions.onPutQuery(suggestion.text) }) }
        }
        items(results.rows, key = { it.id }) { row ->
            ResultRow(
                row = row,
                dark = dark,
                selected = row.id in state.selected,
                onClick = { if (choosing) actions.onToggleSelected(row) else actions.onOpen(row) },
                onLongClick = { actions.onToggleSelected(row) },
            )
        }
    }
}

@Composable
private fun Heading(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp).heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

/** A search to come back to: its text, how it was meant, and the button that lets go of it. */
@Composable
private fun KeptRow(search: KeptSearch, saved: Boolean, onClick: () -> Unit, onEnd: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 20.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (saved) Icons.Star else Icons.History,
            contentDescription = null,
            tint = if (saved) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = search.text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val manner = buildList {
                if (search.filter.isNotEmpty()) add(search.filter)
                when (search.mode) {
                    SearchMode.NAMES -> add(stringResource(R.string.manner_names))
                    SearchMode.CONTENTS -> add(stringResource(R.string.manner_contents))
                    SearchMode.ALL -> Unit
                }
                if (search.matchCase) add(stringResource(R.string.manner_case))
                if (search.wholeWord) add(stringResource(R.string.manner_words))
                if (search.regex) add(stringResource(R.string.manner_regex))
            }.joinToString(" · ")
            if (manner.isNotEmpty()) {
                Text(
                    text = manner,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onEnd) {
            Icon(
                imageVector = Icons.Clear,
                contentDescription = stringResource(if (saved) R.string.unsave_search else R.string.forget_search),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** "Did you mean …?" above results that are few. */
@Composable
private fun SuggestionRow(suggestion: Suggestion, onClick: () -> Unit) {
    val asked = stringResource(R.string.did_you_mean)
    Text(
        text = buildAnnotatedString {
            append(asked)
            append(' ')
            withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)) {
                append(suggestion.text)
            }
            append("?  ·  ")
            append(pluralStringResource(R.plurals.results, suggestion.hits, Format.count(suggestion.hits)))
        },
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
    )
}

@Composable
private fun ResultRow(row: SearchResult, dark: Boolean, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (selected) Chosen() else Tile(row, dark)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = Format.marked(
                    row.name,
                    row.nameHighlights,
                    SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold),
                ),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = Storage.displayPath(row.dir),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.StartEllipsis,
            )
            row.excerpt?.let { excerpt ->
                Spacer(Modifier.height(4.dp))
                Text(
                    text = Format.marked(
                        excerpt.text,
                        excerpt.highlights,
                        SpanStyle(
                            background = MaterialTheme.colorScheme.tertiaryContainer,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            fontWeight = FontWeight.Medium,
                        ),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (row.isDir) Format.date(row.mtime) else Format.size(row.size) + " · " + Format.date(row.mtime),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A square in the colour of the kind of file, with the extension written in it. */
@Composable
private fun Tile(row: SearchResult, dark: Boolean) {
    val color = Format.categoryColor(row.category, dark)
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = if (dark) 0.22f else 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        val extension = Format.extension(row.name)
        when {
            row.isDir -> Icon(Icons.Folder, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
            extension.isEmpty() -> Icon(Icons.File, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            else -> Text(
                text = extension,
                color = color,
                fontSize = if (extension.length > 3) 10.sp else 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

/** In place of the tile of a result that is selected. */
@Composable
private fun Chosen() {
    Box(
        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(24.dp))
    }
}

/** What is said in place of an empty list. */
@Composable
private fun Nothing(state: SearchUiState, modifier: Modifier) {
    val searched = state.query.isNotBlank() || state.filter.isNotEmpty()
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(if (searched) R.string.nothing_found else R.string.nothing_indexed),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        val hint = when {
            !searched && state.status.busy -> R.string.nothing_indexed_busy
            !searched -> null
            state.status.busy -> R.string.nothing_found_busy
            state.hasOptions -> R.string.nothing_found_options
            else -> R.string.nothing_found_hint
        }
        if (hint != null) {
            Text(
                text = stringResource(hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
