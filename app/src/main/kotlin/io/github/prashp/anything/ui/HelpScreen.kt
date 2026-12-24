@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package io.github.prashp.anything.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.prashp.anything.R

/**
 * What can be typed into the search box, and what it finds. The engine is
 * the desktop program's, and so is what it understands.
 */
object Help {
    /** What is typed (several ways: one after the other), and what that finds. */
    class Line(val examples: List<String>, val finds: Int)

    val words = listOf(
        Line(listOf("report 2023"), R.string.help_words_all),
        Line(listOf("\"annual report\""), R.string.help_words_phrase),
        Line(listOf("budget | forecast"), R.string.help_words_either),
        Line(listOf("report -draft"), R.string.help_words_without),
        Line(listOf("rep*t", "b?dget", "*.pdf"), R.string.help_words_wildcards),
        Line(listOf("*balance*"), R.string.help_words_inside),
        Line(listOf("Download/2024"), R.string.help_words_path),
    )

    val filters = listOf(
        Line(listOf("ext:pdf", "ext:doc;docx"), R.string.help_filter_ext),
        Line(listOf("type:image", "type:audio;video"), R.string.help_filter_type),
        Line(listOf("ext:!wav", "type:!folder"), R.string.help_filter_not),
        Line(listOf("name:invoice"), R.string.help_filter_name),
        Line(listOf("path:projects"), R.string.help_filter_path),
        Line(listOf("content:invoice"), R.string.help_filter_content),
        Line(listOf("in:camera", "in:/storage/emulated/0/Music"), R.string.help_filter_in),
        Line(listOf("folder:", "file:"), R.string.help_filter_folder),
        Line(listOf("size:>10mb", "size:1kb..5mb"), R.string.help_filter_size),
        Line(listOf("modified:today", "modified:7d"), R.string.help_filter_modified),
        Line(listOf("modified:2024-03"), R.string.help_filter_month),
        Line(listOf("modified:2024-01..2024-06"), R.string.help_filter_between),
        Line(listOf("regex:^IMG_\\d+"), R.string.help_filter_regex),
    )
}

/** How to search. An example that is touched is searched for. */
@Composable
fun HelpScreen(onBack: () -> Unit, onExample: (String) -> Unit) {
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.help_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Back, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = padding) {
            for ((title, lines) in listOf(R.string.help_words to Help.words, R.string.help_filters to Help.filters)) {
                item(key = title) {
                    Text(
                        text = stringResource(title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                items(lines, key = { it.finds }) { line -> HelpLine(line, onExample) }
            }
            item(key = "more") {
                Text(
                    text = stringResource(R.string.help_more),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
            }
        }
    }
}

@Composable
private fun HelpLine(line: Help.Line, onExample: (String) -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 7.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (example in line.examples) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.clickable { onExample(example) },
                ) {
                    Text(
                        text = example,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }
        Text(
            text = stringResource(line.finds),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
