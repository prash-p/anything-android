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
import androidx.compose.runtime.remember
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

/** The text of a file as the index has it, with the words of the search marked. */
@Composable
fun TextScreen(result: SearchResult, preview: Preview?, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = result.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Back, contentDescription = stringResource(R.string.back))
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
                val blocks = remember(preview) { textBlocks(preview.text, preview.highlights) }
                val list = rememberLazyListState()
                // Begin where the first of the words is.
                LaunchedEffect(blocks) {
                    val first = blocks.indexOfFirst { it.highlights.isNotEmpty() }
                    if (first > 0) list.scrollToItem(first)
                }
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
                        itemsIndexed(blocks) { _, block ->
                            Text(
                                text = Format.marked(block.text, block.highlights, mark),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.fillMaxWidth(),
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
