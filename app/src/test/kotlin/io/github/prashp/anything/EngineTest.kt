package io.github.prashp.anything

import io.github.prashp.anything.engine.Engine
import io.github.prashp.anything.engine.EngineException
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
