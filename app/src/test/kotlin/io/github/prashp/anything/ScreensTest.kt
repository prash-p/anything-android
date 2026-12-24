package io.github.prashp.anything

import androidx.compose.runtime.Composable
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.prashp.anything.engine.Correction
import io.github.prashp.anything.engine.EngineStatus
import io.github.prashp.anything.engine.Excerpt
import io.github.prashp.anything.engine.Preview
import io.github.prashp.anything.engine.SearchRequest
import io.github.prashp.anything.engine.SearchResult
import io.github.prashp.anything.ui.AccessScreen
import io.github.prashp.anything.ui.AnythingTheme
import io.github.prashp.anything.ui.SearchActions
import io.github.prashp.anything.ui.SearchScreen
import io.github.prashp.anything.ui.TextScreen
import io.github.prashp.anything.ui.textBlocks
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The screens, drawn on the computer that runs the tests: each test fails
 * if its screen cannot be drawn, and leaves a picture of it in
 * `app/build/outputs/roborazzi` to be looked at.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class ScreensTest {
    private val storage = "/storage/emulated/0"

    private fun mark(text: String, word: String): List<List<Int>> {
        val at = text.indexOf(word, ignoreCase = true)
        return if (at < 0) emptyList() else listOf(listOf(at, at + word.length))
    }

    private fun result(
        id: Long,
        name: String,
        dir: String,
        category: String,
        size: Long,
        daysAgo: Int,
        excerpt: String? = null,
        isDir: Boolean = false,
    ) = SearchResult(
        id = id,
        name = name,
        dir = "$storage/$dir",
        isDir = isDir,
        size = size,
        mtime = 1_797_000_000L - daysAgo * 86_400L,
        category = category,
        byName = name.contains("invoice", ignoreCase = true),
        byContent = excerpt != null,
        nameHighlights = mark(name, "invoice"),
        excerpt = excerpt?.let { Excerpt(it, mark(it, "invoice")) },
    )

    private val rows = listOf(
        result(1, "Invoice 2026-114.pdf", "Download", "pdf", 184_320, 2, "Invoice no. 2026-114 · Due within 14 days of the date above"),
        result(2, "invoices", "Documents/Tax", "folder", 0, 9, isDir = true),
        result(3, "Invoice template.docx", "Documents/Work", "document", 48_211, 31),
        result(4, "IMG_20261120_101533.jpg", "DCIM/Camera", "image", 3_911_204, 34),
        result(5, "Budget 2026.xlsx", "Documents", "spreadsheet", 96_400, 40, "Open invoice Müller GmbH 1,240.00 paid 2026-11-02"),
        result(6, "notes.md", "Documents/Work", "text", 2_048, 55, "send the invoice to accounting before Friday, then call the landlord"),
        result(7, "Letter to landlord.odt", "Documents", "document", 22_114, 80, "as stated in my invoice of 3 March, the repair was"),
        result(8, "voice memo 12.m4a", "Recordings", "audio", 1_204_552, 120),
    )

    private val searched = SearchUiState(
        access = true,
        ready = true,
        query = "invoice",
        results = Results(
            request = SearchRequest(text = "invoice"),
            total = 37,
            nameHits = 3,
            contentHits = 34,
            elapsedMicros = 2_400,
            rows = rows,
        ),
        status = EngineStatus(entries = 48_211, contentIndexed = 9_312),
    )

    private fun capture(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        captureRoboImage("build/outputs/roborazzi/$name.png") {
            AnythingTheme(dark = dark, dynamic = false, content = content)
        }
    }

    @Test
    fun results() = capture("search-results") { SearchScreen(searched, SearchActions()) }

    @Test
    @Config(qualifiers = "+night")
    fun resultsInTheDark() = capture("search-results-dark", dark = true) { SearchScreen(searched, SearchActions()) }

    @Test
    fun aCorrectedSearchWhileFilesAreRead() = capture("search-corrected") {
        SearchScreen(
            searched.copy(
                query = "invioce",
                kind = Kind.DOCUMENTS,
                results = searched.results!!.copy(
                    request = SearchRequest(text = "invioce", filter = Kind.DOCUMENTS.filter),
                    corrections = listOf(Correction("invioce", listOf("invoice"))),
                ),
                status = EngineStatus(busy = true, entries = 48_211, contentPending = 3_100),
            ),
            SearchActions(),
        )
    }

    @Test
    fun nothingFound() = capture("search-nothing") {
        SearchScreen(
            searched.copy(query = "zebra crossing", results = Results(request = SearchRequest(text = "zebra crossing"))),
            SearchActions(),
        )
    }

    @Test
    fun askingForAccess() = capture("access") { AccessScreen(inSettings = true, onAllow = {}) }

    @Test
    fun theTextOfAFile() {
        val text = (1..40).joinToString("\n") { line ->
            if (line % 7 == 3) "Line $line: the invoice was sent on the day it was written." else "Line $line of a letter that goes on for a while."
        }
        val highlights = Regex("invoice").findAll(text).map { listOf(it.range.first, it.range.last + 1) }.toList()
        capture("text") { TextScreen(rows[6], Preview(text, highlights), onBack = {}) }
    }

    @Test
    fun aLongTextIsCutAtItsLineBreaksWithItsMarks() {
        val text = "one two\nthree four\nfive"
        // "two", and "four\nfive" across a cut.
        val blocks = textBlocks(text, listOf(listOf(4, 7), listOf(14, 23)), size = 5)
        assertEquals(listOf("one two", "three four", "five"), blocks.map { it.text })
        assertEquals(text, blocks.joinToString("\n") { it.text })
        assertEquals(listOf(listOf(listOf(4, 7)), listOf(listOf(6, 10)), listOf(listOf(0, 4))), blocks.map { it.highlights })
    }
}
