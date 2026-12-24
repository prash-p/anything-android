@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package io.github.prashp.anything.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.prashp.anything.Kind
import io.github.prashp.anything.Order
import io.github.prashp.anything.R
import io.github.prashp.anything.Results
import io.github.prashp.anything.SearchUiState
import io.github.prashp.anything.Storage
import io.github.prashp.anything.engine.SearchResult
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

/** What the search screen asks to be done. */
class SearchActions(
    val onQuery: (String) -> Unit = {},
    val onKind: (Kind) -> Unit = {},
    val onOrder: (Order) -> Unit = {},
    val onLoadMore: () -> Unit = {},
    val onOpen: (SearchResult) -> Unit = {},
    val onChoose: (SearchResult) -> Unit = {},
    val onShowIndex: () -> Unit = {},
    val onRescan: () -> Unit = {},
)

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
                SearchBox(state, actions)
                Kinds(state.kind, actions.onKind)
                Summary(state)
                if (state.status.busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
                } else {
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
        },
    ) { padding ->
        val results = state.results
        when {
            results == null -> Unit
            results.rows.isEmpty() -> Nothing(state, Modifier.padding(padding).imePadding())
            else -> ResultList(results, actions, padding)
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
                    modifier = Modifier.fillMaxWidth(),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
                    onKeyboardAction = { keyboard?.hide() },
                )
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
                    Text(
                        text = stringResource(R.string.order_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    for (order in Order.entries) {
                        DropdownMenuItem(
                            text = { Text(stringResource(order.label)) },
                            onClick = {
                                menu = false
                                actions.onOrder(order)
                            },
                            leadingIcon = {
                                if (order == state.order) {
                                    Icon(Icons.Check, contentDescription = null)
                                } else {
                                    Spacer(Modifier.size(24.dp))
                                }
                            },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.menu_index)) },
                        onClick = {
                            menu = false
                            actions.onShowIndex()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.menu_rescan)) },
                        onClick = {
                            menu = false
                            actions.onRescan()
                        },
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
        }
    }
}

@Composable
private fun Kinds(chosen: Kind, onKind: (Kind) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(Kind.entries) { kind ->
            FilterChip(
                selected = kind == chosen,
                onClick = { onKind(kind) },
                label = { Text(stringResource(kind.label)) },
            )
        }
    }
}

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
        status.scanning != null -> stringResource(R.string.status_scanning, Format.count(status.scannedEntries))
        status.busy && status.contentPending > 0 ->
            stringResource(R.string.status_reading, Format.count(status.contentPending))
        results != null && results.request.filter.isEmpty() -> stringResource(R.string.summary_recent)
        results != null -> stringResource(R.string.summary_all, Format.count(results.total))
        else -> ""
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
    )
}

@Composable
private fun ResultList(results: Results, actions: SearchActions, padding: PaddingValues) {
    val list = rememberLazyListState()
    // Another search begins at its beginning.
    LaunchedEffect(results.request) { list.scrollToItem(0) }
    // Near the end of what is there, the results that follow are fetched.
    LaunchedEffect(list, results.rows.size, results.total) {
        snapshotFlow { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= results.rows.size - 15 }
            .distinctUntilChanged()
            .filter { it && !results.complete }
            .collect { actions.onLoadMore() }
    }
    val dark = isSystemInDarkTheme()
    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = padding,
    ) {
        itemsIndexed(results.rows, key = { _, row -> row.id }) { _, row ->
            ResultRow(row, dark, onOpen = { actions.onOpen(row) }, onChoose = { actions.onChoose(row) })
        }
    }
}

@Composable
private fun ResultRow(row: SearchResult, dark: Boolean, onOpen: () -> Unit, onChoose: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onOpen, onLongClick = onChoose)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Tile(row, dark)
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

/** What is said in place of an empty list. */
@Composable
private fun Nothing(state: SearchUiState, modifier: Modifier) {
    val searched = state.query.isNotBlank() || state.kind != Kind.ALL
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
