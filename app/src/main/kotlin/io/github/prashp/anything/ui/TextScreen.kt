@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.prashp.anything.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prashp.anything.R
import io.github.prashp.anything.engine.Preview
import io.github.prashp.anything.engine.SearchResult

/** A piece of a long text, with what is to be marked in it. */
data class TextBlock(val text: String, val highlights: List<List<Int>>)

/**
 * A text cut into pieces at its line breaks, each about [size] characters
 * long, so that a long document is laid out piece by piece as it is
 * scrolled. A match that crosses a cut is marked on both sides of it.
 */
fun textBlocks(text: String, highlights: List<List<Int>>, size: Int = 1500): List<TextBlock> {
    val blocks = ArrayList<TextBlock>()
    var start = 0
    var next = 0
    while (start < text.length) {
        var end = text.indexOf('\n', (start + size).coerceAtMost(text.length))
        end = if (end == -1) text.length else end
        while (next < highlights.size && highlights[next][1] <= start) next++
        val inBlock = ArrayList<List<Int>>()
        var i = next
        while (i < highlights.size && highlights[i][0] < end) {
            inBlock += listOf(maxOf(highlights[i][0], start) - start, minOf(highlights[i][1], end) - start)
            i++
        }
        blocks += TextBlock(text.substring(start, end), inBlock)
        start = end + 1
    }
    return blocks
}

/**
 * Where each match of a text begins, as the piece of [blocks] it is in
 * and the position in that piece. A match that crosses a cut is one match,
 * at its beginning.
 */
fun matchPlaces(blocks: List<TextBlock>, highlights: List<List<Int>>): List<Pair<Int, Int>> {
    // Where each piece begins in the whole text: the pieces, and a line break between two.
    val starts = blocks.runningFold(0) { at, block -> at + block.text.length + 1 }
    return highlights.mapNotNull { it.firstOrNull() }.sorted().distinct().map { start ->
        val block = (starts.indexOfLast { it <= start }).coerceIn(0, (blocks.size - 1).coerceAtLeast(0))
        block to (start - starts[block]).coerceIn(0, blocks.getOrNull(block)?.text?.length ?: 0)
    }
}

/**
 * The text of a file as the index has it, with the words of the search
 * marked. The arrows go from one of them to the next, as F3 does in the
 * desktop program.
 */
@Composable
fun TextScreen(result: SearchResult, preview: Preview?, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val blocks = remember(preview) { preview?.let { textBlocks(it.text, it.highlights) }.orEmpty() }
    val matches = remember(blocks) { matchPlaces(blocks, preview?.highlights.orEmpty()) }
    var current by rememberSaveable(preview) { mutableIntStateOf(0) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = result.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Back, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    if (matches.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.match_of, current + 1, matches.size),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        IconButton(onClick = { current = (current + matches.size - 1) % matches.size }) {
                            Icon(Icons.Up, contentDescription = stringResource(R.string.match_previous))
                        }
                        IconButton(onClick = { current = (current + 1) % matches.size }) {
                            Icon(Icons.Down, contentDescription = stringResource(R.string.match_next))
                        }
                    }
                },
            )
        },
    ) { padding ->
        when {
            preview == null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            preview.text.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.no_text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> {
                val list = rememberLazyListState()
                // How each piece on the screen is laid out: says where in it a match is.
                val layouts = remember(blocks) { HashMap<Int, TextLayoutResult>() }
                val lead = with(LocalDensity.current) { 96.dp.roundToPx() }
                // Begin where the first of the words is, and go to the one
                // that is stepped to: first to its piece, which is laid out
                // then, and then to its line, a little below the top.
                LaunchedEffect(blocks, current) {
                    val (block, offset) = matches.getOrNull(current) ?: return@LaunchedEffect
                    list.scrollToItem(block)
                    withFrameNanos { }
                    val layout = layouts[block] ?: return@LaunchedEffect
                    val line = layout.getLineForOffset(offset.coerceAtMost(layout.layoutInput.text.length))
                    val top = layout.getLineTop(line).toInt()
                    if (block > 0 || top > lead) list.scrollToItem(block, (top - lead).coerceAtLeast(0))
                }
                val now = matches.getOrNull(current)
                val currentMark = SpanStyle(
                    background = MaterialTheme.colorScheme.primary,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                val mark = SpanStyle(
                    background = MaterialTheme.colorScheme.tertiaryContainer,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    fontWeight = FontWeight.Medium,
                )
                SelectionContainer {
                    LazyColumn(
                        state = list,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 20.dp,
                            end = 20.dp,
                            top = padding.calculateTopPadding() + 8.dp,
                            bottom = padding.calculateBottomPadding() + 24.dp,
                        ),
                    ) {
                        itemsIndexed(blocks) { index, block ->
                            val marked = Format.marked(block.text, block.highlights, mark)
                            // The match that was stepped to stands out from the others.
                            val here = now?.takeIf { it.first == index }
                                ?.let { (_, offset) -> block.highlights.firstOrNull { it[0] == offset } }
                            Text(
                                text = if (here == null) {
                                    marked
                                } else {
                                    buildAnnotatedString {
                                        append(marked)
                                        addStyle(currentMark, here[0], here[1].coerceAtMost(block.text.length))
                                    }
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.fillMaxWidth(),
                                onTextLayout = { layouts[index] = it },
                            )
                        }
                        if (preview.truncated) {
                            item {
                                Text(
                                    text = stringResource(R.string.text_truncated),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
