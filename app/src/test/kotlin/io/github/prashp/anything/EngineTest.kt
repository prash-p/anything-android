package io.github.prashp.anything

import io.github.prashp.anything.engine.BinItem
import io.github.prashp.anything.engine.Engine
import io.github.prashp.anything.engine.EngineException
import io.github.prashp.anything.engine.Filter
import io.github.prashp.anything.engine.PageInfo
import io.github.prashp.anything.engine.PageReader
import io.github.prashp.anything.engine.SearchRequest
import io.github.prashp.anything.engine.SortKey
import io.github.prashp.anything.engine.TakenAnswer
import io.github.prashp.anything.engine.TakenName
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The real engine, called through JNI on the computer that runs the tests:
 * what the app calls is what is tested, the native library included.
 */
class EngineTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var docs: File
    private lateinit var engine: Engine

    @Before
    fun open() {
        docs = temp.newFolder("docs")
        File(docs, "Holiday plan.txt").writeText("We leave for the mountains in August.")
        File(docs, "notes").mkdir()
        File(docs, "notes/shopping.md").writeText("bread, butter and a holiday guide")
        File(docs, "Übersicht 😀.txt").writeText("Zahlen für das Jahr")
        engine = Engine.open(temp.newFolder("data"))
        engine.addRoot(docs.path)
        assertTrue("indexing takes too long", engine.waitIdle(60_000))
    }

    @After
    fun close() {
        engine.close()
    }

    @Test
    fun filesAreFoundByNameAndByText() {
        val page = engine.search(SearchRequest(text = "holiday"))!!
        assertEquals(2, page.total)
        assertEquals(listOf("Holiday plan.txt", "shopping.md"), page.results.map { it.name })

        val byName = page.results[0]
        assertTrue(byName.byName)
        assertEquals(File(docs, "Holiday plan.txt").path, byName.path)
        assertEquals(listOf(listOf(0, 7)), byName.nameHighlights)
        assertEquals("text", byName.category)

        val byText = page.results[1]
        assertTrue(byText.byContent)
        val excerpt = byText.excerpt!!
        val (start, end) = excerpt.highlights.single()
        assertEquals("holiday", excerpt.text.substring(start, end))
    }

    @Test
    fun aResultSaysWhenItWasLastChanged() {
        val file = File(docs, "from 2001.txt").apply { writeText("a long time ago") }
        assertTrue(file.setLastModified(1_000_000_000_000L))
        engine.rescan()
        assertTrue(engine.waitIdle(60_000))
        val result = engine.search(SearchRequest(text = "2001"))!!.results.single()
        assertEquals(1_000_000_000L, result.mtime)
        assertEquals("15 B", io.github.prashp.anything.ui.Format.size(result.size, java.util.Locale.US))
        assertTrue("2001" in io.github.prashp.anything.ui.Format.date(result.mtime, locale = java.util.Locale.US))
    }

    @Test
    fun highlightsCountAsStringsOfTheJvmCount() {
        val result = engine.search(SearchRequest(text = "txt übersicht"))!!.results.single()
        // "😀" is two chars of a String; the engine counts it as four bytes.
        assertEquals("Übersicht 😀.txt", result.name)
        assertEquals(
            listOf("Übersicht", "txt"),
            result.nameHighlights.map { (start, end) -> result.name.substring(start, end) },
        )
    }

    @Test
    fun resultsAreSortedAndComeInPages() {
        val request = SearchRequest(text = "", sort = SortKey.NAME)
        val all = engine.search(request)!!
        assertEquals(4, all.total)
        val second = engine.search(request, offset = 1, limit = 2)!!
        assertEquals(1, second.offset)
        assertEquals(all.results.subList(1, 3), second.results)
    }

    @Test
    fun aMisspeltWordIsForgivenAndSaid() {
        val page = engine.search(SearchRequest(text = "mountians"))!!
        assertEquals(1, page.total)
        assertEquals("mountians", page.corrections.single().typed)
        assertEquals(listOf("mountains"), page.corrections.single().used)
    }

    @Test
    fun theTextOfAResultIsShownWithItsMatches() {
        val result = engine.search(SearchRequest(text = "august"))!!.results.single()
        val preview = engine.preview(result.id)!!
        assertEquals("We leave for the mountains in August.", preview.text)
        val (start, end) = preview.highlights.single()
        assertEquals("August", preview.text.substring(start, end))
        assertFalse(preview.truncated)
        // A folder has no text.
        val folder = engine.search(SearchRequest(text = "notes"))!!.results.first { it.isDir }
        assertNull(engine.preview(folder.id))
    }

    @Test
    fun theStatusAndTheSettingsSayWhatIsIndexed() {
        val status = engine.status()
        assertFalse(status.busy)
        assertEquals(4, status.entries)
        assertEquals(3, status.contentIndexed)
        assertEquals(listOf(docs.path), engine.roots())
        assertTrue(engine.readsContents())

        engine.excludeFolder(File(docs, "notes").path)
        assertTrue(engine.waitIdle(60_000))
        assertEquals(listOf(File(docs, "notes").path), engine.excludedFolders())
        assertEquals(0, engine.search(SearchRequest(text = "shopping"))!!.total)

        engine.setReadsContents(false)
        assertTrue(engine.waitIdle(60_000))
        assertFalse(engine.readsContents())
        assertEquals(0, engine.search(SearchRequest(text = "august"))!!.total)
        assertEquals(1, engine.search(SearchRequest(text = "plan"))!!.total)
    }

    @Test
    fun whatIsIndexedCanBeChanged() {
        assertEquals(emptyList<String>(), engine.settings().namesOnly)
        engine.setNamesOnly(docs.path, true)
        assertTrue(engine.waitIdle(60_000))
        assertEquals(listOf(docs.path), engine.settings().namesOnly)
        assertEquals(0, engine.search(SearchRequest(text = "mountains"))!!.total)
        engine.setNamesOnly(docs.path, false)
        assertTrue(engine.waitIdle(60_000))
        assertEquals(1, engine.search(SearchRequest(text = "mountains"))!!.total)

        File(docs, ".secret.txt").writeText("hidden away")
        File(docs, "scratch.tmp").writeText("of no interest")
        engine.rescan()
        assertTrue(engine.waitIdle(60_000))
        assertEquals(0, engine.search(SearchRequest(text = "secret"))!!.total)
        assertEquals(1, engine.search(SearchRequest(text = "scratch"))!!.total)

        engine.setIndexHidden(true)
        engine.setExcludePatterns(engine.settings().excludePatterns + "*.tmp")
        assertTrue(engine.waitIdle(60_000))
        val settings = engine.settings()
        assertTrue(settings.indexHidden)
        assertTrue("*.tmp" in settings.excludePatterns)
        assertEquals(1, engine.search(SearchRequest(text = "secret"))!!.total)
        assertEquals(0, engine.search(SearchRequest(text = "scratch"))!!.total)
    }

    @Test
    fun anotherSpellingIsSuggestedWhenItFindsMore() {
        repeat(12) { File(docs, "letter $it.txt").writeText("we will receive the parcel") }
        File(docs, "typo.txt").writeText("did you recieve it")
        engine.rescan()
        assertTrue(engine.waitIdle(60_000))

        val asked = SearchRequest(text = "recieve")
        val found = engine.search(asked)!!
        assertEquals(1, found.total)
        val suggestion = engine.suggest(asked, found.total)!!
        assertEquals("receive", suggestion.text)
        assertEquals(12, suggestion.hits)
        assertEquals("recieve", suggestion.corrections.single().typed)

        val plenty = SearchRequest(text = "receive")
        assertNull(engine.suggest(plenty, engine.search(plenty)!!.total))
    }

    /** The paths of what a search finds. */
    private fun found(text: String): List<String> = engine.search(SearchRequest(text = text))!!.results.map { it.path }

    /** The index hears of a change, and takes a moment for it. */
    private fun assertSoon(message: String, holds: () -> Boolean) = assertTrue(
        message,
        (0 until 100).any {
            Thread.sleep(50)
            holds()
        },
    )

    @Test
    fun aFileTheAppDeletedIsGoneAtOnce() {
        val file = File(docs, "Holiday plan.txt")
        assertTrue(file.delete())
        engine.pathsChanged(listOf(file.path))
        assertSoon("the deleted file is still found") { found("mountains").isEmpty() }
    }

    @Test
    fun theTextInPicturesIsReadByTheAppsRecogniser() {
        // Stands in for ML Kit: reads the same words in every picture.
        class Reads : PageReader {
            override val name = "Stand-in"
            override val languages = listOf("Latin")
            val sizes = java.util.Collections.synchronizedList(mutableListOf<String>())

            override fun read(pixels: ByteArray, width: Int, height: Int, languages: String): String {
                assertEquals(width * height, pixels.size)
                assertEquals("Latin", languages)
                if (width == 300) throw IllegalStateException("a picture that cannot be read")
                sizes += "${width}x$height"
                return PageReader.Words().apply {
                    word(10, 10, 80, 20, "Wombat")
                    word(100, 10, 90, 20, " crossing ")
                    endOfLine()
                    word(10, 40, 60, 20, "ahead")
                    endOfLine()
                }.toString()
            }
        }
        fun picture(name: String, width: Int) {
            val image = java.awt.image.BufferedImage(width, 120, java.awt.image.BufferedImage.TYPE_3BYTE_BGR)
            image.createGraphics().apply {
                color = java.awt.Color.WHITE
                fillRect(0, 0, width, 120)
                dispose()
            }
            val file = File(docs, name)
            // Not compressed: a picture of a few bytes is taken for an icon and not read.
            assertTrue(javax.imageio.ImageIO.write(image, "bmp", file))
            // A file that was written just now may still be written: it would wait.
            file.setLastModified(System.currentTimeMillis() - 3 * 86_400_000L)
        }
        picture("sign.bmp", 400)
        picture("smudge.bmp", 300)

        val reads = Reads()
        Engine.open(temp.newFolder("data-with-reader"), reads).use { reading ->
            reading.addRoot(docs.path)
            assertTrue("reading takes too long", reading.waitIdle(120_000))
            assertEquals(listOf("400x120"), reads.sizes.toList())
            val found = reading.search(SearchRequest(text = "wombat crossing"))!!
            assertEquals(listOf("sign.bmp"), found.results.map { it.name })
            assertTrue(found.results.single().byContent)
            assertEquals("Wombat crossing\nahead", reading.preview(found.results.single().id)!!.text)
            val status = reading.status()
            assertEquals("Stand-in (Latin)", status.ocrReader)
            assertEquals(0, status.ocrWaiting)
            assertEquals(1L, status.ocrPagesRead)
            assertTrue(reading.settings().readsPictures)

            // Switched off, pictures are found by their names again.
            reading.setReadsPictures(false)
            assertTrue(reading.waitIdle(120_000))
            assertFalse(reading.settings().readsPictures)
            assertEquals(0, reading.search(SearchRequest(text = "wombat"))!!.total)
            assertEquals(1, reading.search(SearchRequest(text = "sign"))!!.total)
        }

        // Without a reader, as before.
        assertEquals(null, engine.status().ocrReader)
        assertEquals(0, engine.search(SearchRequest(text = "wombat"))!!.total)
    }

    @Test
    fun theIndexIsStillThereWhenTheAppWasStoppedWithoutWarning() {
        // Android stops an app without telling it. What is on the disk
        // then is what is there while the engine runs and has nothing to do.
        val data = temp.newFolder("data-stopped")
        val later = temp.newFolder("data-later")
        Engine.open(data).use { first ->
            first.addRoot(docs.path)
            assertTrue(first.waitIdle(60_000))
            data.copyRecursively(later, overwrite = true)
        }
        Engine.open(later).use { second ->
            // At once, before the folders have been gone through again:
            // by name, and by the text that was read the last time.
            assertEquals(1, second.search(SearchRequest(text = "shopping"))!!.total)
            assertEquals(1, second.search(SearchRequest(text = "mountains"))!!.total)
            // Going through them finds nothing new, and no file is read again.
            assertTrue(second.waitIdle(60_000))
            val status = second.status()
            assertEquals(4, status.entries)
            assertEquals(3, status.contentIndexed)
            assertEquals(0L, status.filesRead)
            assertTrue("the folders were gone through before", status.lastChecked != null)
        }
    }

    @Test
    fun aNewFileIsFoundWithoutBeingAskedFor() {
        File(docs, "invoice 2026.txt").writeText("to be paid by January")
        // The engine watches the folder; give it the moment it takes.
        val found = (1..100).any {
            Thread.sleep(100)
            engine.search(SearchRequest(text = "january"))?.total == 1
        }
        assertTrue("a file written after indexing is found", found)
    }

    @Test
    fun failuresArriveAsExceptionsWithTheirReason() {
        val error = assertThrows(EngineException::class.java) {
            engine.addRoot(File(docs, "not there").path)
        }
        assertNotNull(error.message)
        assertTrue(error.message!!, error.message!!.startsWith("cannot add the folder"))

        engine.close()
        val closed = assertThrows(EngineException::class.java) { engine.status() }
        assertEquals("the engine is closed", closed.message)
    }

    // ---- Read in a process of their own -----------------------------------

    /** A PDF with a line of text on each page, in a font that every reader has to have. */
    private fun pdf(vararg pages: String): ByteArray {
        val objects = mutableListOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [${pages.indices.joinToString(" ") { "${4 + it * 2} 0 R" }}] /Count ${pages.size} >>",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>",
        )
        pages.forEachIndexed { page, text ->
            val stream = "BT /F1 24 Tf 40 100 Td ($text) Tj ET"
            objects += "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 400 200] /Contents ${5 + page * 2} 0 R " +
                "/Resources << /Font << /F1 3 0 R >> >> >>"
            objects += "<< /Length ${stream.length} >>\nstream\n$stream\nendstream"
        }
        val out = StringBuilder("%PDF-1.4\n")
        val offsets = objects.mapIndexed { index, body ->
            out.length.also { out.append("${index + 1} 0 obj\n$body\nendobj\n") }
        }
        val xref = out.length
        out.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { out.append("%010d 00000 n \n".format(it)) }
        out.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toString().toByteArray(Charsets.ISO_8859_1)
    }

    @Test
    fun documentsAreReadAndDrawnInAProcessOfTheirOwn() {
        File(docs, "river.pdf").writeBytes(pdf("The otter ledger", "No other Otter was seen"))
        assertFalse("nobody named the program", engine.status().readsApart)

        val worker = File(System.getProperty("anything.worker")!!)
        Engine.open(temp.newFolder("data-apart"), worker = worker).use { apart ->
            apart.addRoot(docs.path)
            assertTrue(apart.waitIdle(60_000))
            assertTrue(apart.status().readsApart)
            val result = apart.search(SearchRequest(text = "otter"))!!.results.single()
            assertTrue(result.paged)
            assertFalse(apart.search(SearchRequest(text = "mountains"))!!.results.single().paged)

            apart.search(SearchRequest(text = "otter"))
            val first = apart.page(result.id, 0, 600, 600)
            assertEquals(2, first.info.pages)
            assertEquals(600 to 300, first.info.width to first.info.height)
            assertEquals(600 * 300 * 4, first.pixels.remaining())
            assertEquals(listOf(0, 1), first.info.matchPages)
            assertEquals(listOf(listOf(0, 0)), first.info.matches)
            // The word is written where its box is: something there is dark.
            val (left, top, width, height) = first.info.spots.single().single()
            fun at(units: Int, size: Int) = (units / PageInfo.UNITS * size).toInt()
            val dark = (at(top, 300) until at(top + height, 300)).sumOf { y ->
                (at(left, 600) until at(left + width, 600)).count { x -> first.pixels.get((y * 600 + x) * 4).toInt() and 0xFF < 128 }
            }
            assertTrue("the word is drawn: $dark", dark > 20)
            assertEquals(listOf(listOf(1, 0)), apart.page(result.id, 1, 600, 600).info.matches)
            assertThrows(EngineException::class.java) { apart.page(result.id, 2, 600, 600) }
        }
    }

    // ---- Filters ------------------------------------------------------------

    @Test
    fun filtersAreKeptAndNarrowASearchDown() {
        val standard = Engine.standardFilters()
        assertEquals(standard, engine.filters())
        // The searches that the first version kept are narrowed down with these.
        assertTrue(standard.map { it.name }.containsAll(listOf("Documents", "Images", "Audio", "Video", "Archives", "Folders")))
        assertEquals(emptyList<Filter>(), standard.filter { it.problems.isNotEmpty() })

        val mine = engine.setFilters(listOf(Filter("Notes", "in:notes"), Filter("Odd", "size:>big")))
        assertEquals(listOf("Notes", "Odd"), mine.map { it.name })
        assertEquals(emptyList<String>(), mine[0].problems)
        assertTrue(mine[1].problems.isNotEmpty())
        assertEquals(mine, engine.filters())
        assertEquals(mine[1].problems, Engine.filterProblems("size:>big"))

        val found = engine.search(SearchRequest(text = "holiday", filter = "in:notes"))!!
        assertEquals(listOf("shopping.md"), found.results.map { it.name })
        assertEquals(standard, engine.setFilters(standard))
    }

    @Test
    fun aFolderIsSearchedByItself() {
        val search = Engine.searchIn(File(docs, "notes").path)!!
        assertEquals(listOf("shopping.md"), engine.search(SearchRequest(text = search + "holiday"))!!.results.map { it.name })
        assertEquals(1, engine.search(SearchRequest(text = search))!!.total)
        assertNull(Engine.searchIn("/a \"quoted\" folder"))
    }

    // ---- Moving and deleting --------------------------------------------------

    private val volumes get() = listOf(docs.path)

    private fun names(folder: File = docs) = folder.list()!!.filter { it != ".AnythingBin" }.sorted()

    @Test
    fun filesAreMovedAndMovedBack() {
        val notes = File(docs, "notes")
        val plan = engine.planMove(listOf(File(docs, "Holiday plan.txt").path, notes.path), notes.path)
        assertEquals(1, plan.count)
        assertEquals(1, plan.intoItself)
        assertEquals(emptyList<TakenName>(), plan.taken)

        val moved = engine.carryOut(TakenAnswer.SKIP, volumes)
        assertEquals(1, moved.moved)
        assertEquals(listOf(File(docs, "Holiday plan.txt").path, File(notes, "Holiday plan.txt").path), moved.only)
        assertEquals(listOf("Holiday plan.txt", "shopping.md"), names(notes))
        assertNull("nothing is under way", engine.moveProgress())
        assertSoon("it is found where it is now") { found("mountains") == listOf(File(notes, "Holiday plan.txt").path) }

        val back = engine.takeBack(volumes)!!
        assertEquals(1, back.back)
        assertFalse(back.more)
        assertTrue(File(docs, "Holiday plan.txt").isFile)
        assertNull(engine.takeBack(volumes))
    }

    @Test
    fun aNameThatIsTakenIsAskedAboutAndNothingIsLost() {
        val notes = File(docs, "notes")
        val there = File(notes, "Holiday plan.txt").apply { writeText("the old plan") }
        val file = File(docs, "Holiday plan.txt")
        val plan = engine.planMove(listOf(file.path), notes.path)
        assertEquals(listOf(TakenName("Holiday plan.txt")), plan.taken)

        assertEquals(1, engine.carryOut(TakenAnswer.REPLACE, volumes).replaced)
        assertEquals("We leave for the mountains in August.", there.readText())
        val item = Engine.bin(volumes).single()
        assertEquals("Holiday plan.txt" to notes.path, item.name to item.dir)

        // Taken back, both are where they were.
        assertEquals(1, engine.takeBack(volumes)!!.back)
        assertEquals("the old plan", there.readText())
        assertEquals("We leave for the mountains in August.", file.readText())
        assertEquals(emptyList<BinItem>(), Engine.bin(volumes))

        engine.planMove(listOf(file.path), notes.path)
        assertEquals(1, engine.carryOut(TakenAnswer.KEEP_BOTH, volumes).moved)
        assertEquals(listOf("Holiday plan (2).txt", "Holiday plan.txt", "shopping.md"), names(notes))
    }

    @Test
    fun whatIsDeletedIsInTheBinAndCanBePutBack() {
        val before = names()
        val notes = File(docs, "notes")
        val report = engine.delete(listOf(notes.path, File(docs, "Holiday plan.txt").path), volumes)
        assertEquals(2, report.done.size)
        assertEquals(0, report.failed)
        assertEquals(listOf("Übersicht 😀.txt"), names())
        assertSoon("what is in the bin is still found") { found("holiday").isEmpty() }

        val items = Engine.bin(volumes)
        assertEquals(setOf("notes", "Holiday plan.txt"), items.map { it.name }.toSet())
        assertTrue(items.all { it.dir == docs.path && it.deleted != null })
        assertEquals(0, Engine.expireBin(volumes))
        assertEquals(2, Engine.bin(volumes).size)

        val restored = engine.restore(report.done.map { (_, id) -> id }, volumes)
        assertEquals(2, restored.done.size)
        assertEquals(before, names())
        assertEquals("bread, butter and a holiday guide", File(notes, "shopping.md").readText())
        assertSoon("what was put back is not found") { found("holiday").size == 2 }

        engine.delete(listOf(notes.path), volumes)
        assertEquals(0, Engine.deleteForGood(Engine.bin(volumes).map { it.id }, volumes))
        assertEquals(emptyList<BinItem>(), Engine.bin(volumes))
        assertFalse(notes.exists())
        // Nothing but what is in a bin can be deleted for good.
        assertEquals(1, Engine.deleteForGood(listOf(File(docs, "Holiday plan.txt").path), volumes))
        assertTrue(File(docs, "Holiday plan.txt").isFile)
    }

    @Test
    fun theLibrarySaysItsVersion() {
        assertTrue(Engine.nativeVersion().matches(Regex("""\d+\.\d+\.\d+""")))
    }
}
