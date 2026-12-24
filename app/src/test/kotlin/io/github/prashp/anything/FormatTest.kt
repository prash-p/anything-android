package io.github.prashp.anything

import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import io.github.prashp.anything.ui.Format
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test
    fun sizesAreWrittenInStepsOfAThousand() {
        val us = Locale.US
        assertEquals("0 B", Format.size(0, us))
        assertEquals("999 B", Format.size(999, us))
        assertEquals("1.0 kB", Format.size(1000, us))
        assertEquals("48.2 kB", Format.size(48_211, us))
        assertEquals("184 kB", Format.size(184_320, us))
        assertEquals("1.0 MB", Format.size(999_950, us))
        assertEquals("3.9 MB", Format.size(3_911_204, us))
        assertEquals("2.5 GB", Format.size(2_500_000_000, us))
        assertEquals("3,9 MB", Format.size(3_911_204, Locale.GERMANY))
    }

    @Test
    fun theTimeOfASearchIsShortToRead() {
        val us = Locale.US
        assertEquals("0.4 ms", Format.elapsed(400, us))
        assertEquals("2 ms", Format.elapsed(2_400, us))
        assertEquals("1.5 s", Format.elapsed(1_500_000, us))
    }

    @Test
    fun theTileShowsAShortExtensionOrNone() {
        assertEquals("PDF", Format.extension("Invoice 2026.pdf"))
        assertEquals("DOCX", Format.extension("a.b.docx"))
        assertEquals("", Format.extension("README"))
        assertEquals("", Format.extension("archive.torrent"))
        assertEquals("", Format.extension(".nomedia"))
        assertEquals("", Format.extension("ends with a dot."))
    }

    @Test
    fun marksThatDoNotFitTheTextAreLeftOut() {
        val bold = SpanStyle(fontWeight = FontWeight.Bold)
        val marked = Format.marked("holiday plan", listOf(listOf(0, 7), listOf(8, 99), listOf(50, 60), listOf(3)), bold)
        assertEquals("holiday plan", marked.text)
        assertEquals(listOf(0 to 7, 8 to 12), marked.spanStyles.map { it.start to it.end })
    }
}
