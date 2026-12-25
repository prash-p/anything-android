package io.github.prashp.anything

import io.github.prashp.anything.engine.Engine
import io.github.prashp.anything.engine.EngineException
import io.github.prashp.anything.engine.PageReader
import io.github.prashp.anything.engine.SearchRequest
import io.github.prashp.anything.engine.SortKey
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

    @Test
    fun aFileTheAppDeletedIsGoneAtOnce() {
        val file = File(docs, "Holiday plan.txt")
        assertTrue(file.delete())
        engine.pathsChanged(listOf(file.path))
        val gone = (0 until 100).any {
            Thread.sleep(50)
            engine.search(SearchRequest(text = "mountains"))!!.total == 0
        }
        assertTrue("the deleted file is still found", gone)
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

    @Test
    fun theLibrarySaysItsVersion() {
        assertTrue(Engine.nativeVersion().matches(Regex("""\d+\.\d+\.\d+""")))
    }
}
