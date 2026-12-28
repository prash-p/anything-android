package io.github.prashp.anything

import android.Manifest
import android.app.Application
import android.os.Looper
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.espresso.Espresso
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.prashp.anything.engine.Engine
import io.github.prashp.anything.engine.PageReader
import io.github.prashp.anything.engine.SearchMode
import io.github.prashp.anything.engine.SearchResult
import java.io.File
import java.text.SimpleDateFormat
import java.time.Duration
import java.util.Date
import java.util.Locale
import javax.imageio.ImageIO
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment

/**
 * Takes the pictures of the demo video (`scripts/demo`): the app itself,
 * its activity, its view model and its engine, started on the computer
 * that runs the tests and used as a person would use it. It is typed
 * into, touched and photographed after every key.
 *
 * What it searches is the storage of a phone that
 * `scripts/demo/make_storage.py` made, in the folder where Android has
 * it. Left out of the tests unless Gradle is told where the pictures go:
 * `-Panything.demo=<folder>`.
 *
 * Two things are not the phone's. Nothing shows a keyboard here. And the
 * text in pictures is read by Tesseract ([TesseractReader]): ML Kit, which
 * reads it in the app, runs on a device only.
 *
 * Android 10, where the app has its own colours and is given access in a
 * dialog; the screen is that of a phone, less the bars of the system at
 * its top and bottom, which the video draws.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w411dp-h840dp-night-420dpi")
class DemoShots {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val out = File(System.getProperty("anything.demo") ?: "build/demo")
    /** Where Android has the storage of a phone, and where the app hands out files from. */
    private val storage = File("/storage/emulated/0")
    private val app: AnythingApp get() = ApplicationProvider.getApplicationContext<Application>() as AnythingApp

    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var model: SearchViewModel
    private var engine: Engine? = null

    private var taken = 0
    private val pictures = LinkedHashMap<String, JsonObject>()
    private val places = LinkedHashMap<String, JsonArray>()
    private val found = LinkedHashMap<String, JsonObject>()

    @After
    fun close() {
        if (::scenario.isInitialized) scenario.close()
        engine?.close()
    }

    // ---- The tools -------------------------------------------------------

    private val state: SearchUiState get() = model.state.value

    /** Let what is going on come to rest: the answers of the engine, the screen. */
    private fun settle(millis: Long = 5000, until: () -> Boolean = { true }) {
        val end = System.currentTimeMillis() + millis
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            if (until()) return
            check(System.currentTimeMillis() < end) { "waited $millis ms in vain" }
            Thread.sleep(10)
        }
    }

    /** The results on the screen are those of the search that the screen says. */
    private fun answered() {
        settle(30_000) {
            val now = state
            val request = now.results?.request
            val order = if (now.query.isBlank() && now.order == Order.RELEVANCE) Order.NEWEST else now.order
            val filter = now.filters.find { it.name == now.filter }?.search.orEmpty()
            request != null && request.text == now.query && request.filter == filter &&
                request.mode == now.mode && request.matchCase == now.matchCase &&
                request.wholeWord == now.wholeWord && request.regex == now.regex &&
                request.sort == order.key && request.reverse == order.reverse
        }
        // "Did you mean …?" comes a moment after the results.
        repeat(8) {
            Thread.sleep(15)
            settle()
        }
    }

    /** Time goes by on the phone: a search that stands this long is remembered. */
    private fun pass(millis: Long = 2600) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        compose.mainClock.advanceTimeBy(millis)
        settle()
    }

    /** A picture of the screen, with everything that is on it: menus, sheets and dialogs too. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun shot(name: String) {
        settle()
        check(name !in pictures) { "two pictures are called $name" }
        val file = File(out, "%03d-%s.png".format(++taken, name))
        captureScreenRoboImage(file)
        val picture = ImageIO.read(file)
        fun colour(x: Int, y: Int) = JsonPrimitive("#%06x".format(picture.getRGB(x, y) and 0xffffff))
        pictures[name] = JsonObject(
            mapOf(
                "file" to JsonPrimitive(file.name),
                // The colours at its top and bottom: the bars of the system go on in them.
                "top" to colour(6, 3),
                "bottom" to colour(6, picture.height - 4),
            ),
        )
    }

    /** Remember where something is on the screen, in pixels of the pictures. */
    private fun place(key: String, node: SemanticsNodeInteraction): SemanticsNodeInteraction {
        check(key !in places) { "two places are called $key" }
        val found = node.fetchSemanticsNode()
        val at = found.positionOnScreen
        places[key] = JsonArray(listOf(at.x, at.y, found.size.width.toFloat(), found.size.height.toFloat()).map { JsonPrimitive(it) })
        return node
    }

    private fun text(text: String, substring: Boolean = false) =
        compose.onAllNodesWithText(text, substring = substring, useUnmergedTree = true).onFirst()

    private fun described(description: String) = compose.onNode(hasContentDescription(description))
    private fun box() = compose.onNode(hasSetTextAction())

    /** Touch something, having remembered where it is. */
    private fun touch(key: String, node: SemanticsNodeInteraction) {
        place(key, node).performClick()
        settle()
    }

    private fun hold(key: String, node: SemanticsNodeInteraction) {
        place(key, node).performTouchInput { longClick() }
        settle()
    }

    /** Type into the search box, a picture after every key: "lisbon-1", "lisbon-2", … */
    private fun type(name: String, text: String) {
        for (length in 1..text.length) {
            box().performTextInput(text[length - 1].toString())
            answered()
            shot("$name-$length")
        }
    }

    /** Empty the search box with its button. */
    private fun clear(name: String) {
        touch("$name-clear", described("Clear"))
        answered()
        shot("blank-$name")
    }

    /** The button that goes back, of the phone. */
    private fun back() {
        Espresso.pressBack()
        settle()
    }

    /** The menu of the search box, and one of its lines. */
    private fun menu(name: String, line: String) {
        touch("$name-more", described("More"))
        shot("$name-menu")
        touch("$name-line", text(line))
    }

    /** A picture that was found is for the video to show beside the phone. */
    private fun found(key: String, row: SearchResult) {
        val copy = "found-$key.${row.name.substringAfterLast('.')}"
        File(row.path).copyTo(File(out, copy))
        found[key] = JsonObject(mapOf("file" to JsonPrimitive(copy), "name" to JsonPrimitive(row.name)))
    }

    /** The files of the results on the screen, in their order. */
    private fun files() = state.results!!.rows.filter { !it.isDir }

    // ---- The film ---------------------------------------------------------

    @Test
    fun film() {
        assumeTrue("no storage to search at $storage", File(storage, "DCIM").isDirectory)
        out.deleteRecursively()
        out.mkdirs()
        ShadowEnvironment.setExternalStorageDirectory(storage.toPath())

        // The first screen: the app asks to be let at the files.
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { model = ViewModelProvider(it)[SearchViewModel::class.java] }
        shot("access")
        place("access-private", text("Everything stays", substring = true))
        place("allow", text("Allow access to files"))

        // It is allowed, and goes through the storage for the first time.
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        open()
        model.checkAccess()
        settle(20_000) { state.ready }
        var seen = 0
        val started = System.currentTimeMillis()
        while (true) {
            compose.mainClock.advanceTimeBy(600)
            settle()
            val status = state.status
            if (!status.busy && status.entries > 0 && engine!!.waitIdle(50)) break
            if (seen < 400) shot("index-${++seen}")
            check(System.currentTimeMillis() - started < 900_000) { "the storage is not gone through after a quarter of an hour" }
            Thread.sleep(100)
        }
        pass(2500)
        answered()
        shot("start")
        place("start-count", text("files and folders", substring = true))

        // Results on every keystroke, from names and from contents.
        type("lisbon", "lisbon")
        place("in-name", text("Lisbon itinerary.docx"))
        place("in-text", text("14 to 18 May", substring = true))
        pass()

        // The text of a file, and from match to match in it.
        hold("text-hold", text("Lisbon itinerary.docx"))
        shot("text-selected")
        touch("text-more", described("More"))
        shot("text-menu")
        touch("text-line", text("Show text"))
        settle(20_000) { state.preview != null }
        compose.mainClock.advanceTimeBy(200)
        shot("text-1")
        for (match in 2..5) {
            touch("text-next-$match", described("The next match"))
            compose.mainClock.advanceTimeBy(200)
            shot("text-$match")
        }
        back()
        shot("text-back")

        // The words in a photograph, and in a screenshot.
        clear("photo")
        type("photo", "pastel de nata")
        place("photo-row", text(files().first().name))
        found("photo", files().first())
        pass()
        clear("chat")
        type("chat", "wifi password")
        place("chat-row", text(files().first().name))
        found("chat", files().first())
        pass()

        // A word that is misspelt: found all the same; and another spelling offered.
        clear("mistake")
        type("mistake", "insurence")
        place("mistake-said", text("Nothing found for", substring = true))
        clear("meant")
        type("meant", "recieve")
        touch("meant-touch", text("Did you mean", substring = true))
        answered()
        shot("meant-taken")

        // A kind of file, with one touch.
        clear("kinds")
        for (kind in listOf("Images", "Documents", "Audio")) {
            touch("kind-$kind", text(kind))
            answered()
            shot("kind-$kind")
        }
        touch("kind-All", text("All"))
        answered()
        shot("kind-All")

        // The language of the desktop program, and the page that says how.
        menu("help", "How to search")
        shot("help")
        touch("help-example", text("budget | forecast"))
        answered()
        shot("either")
        pass()
        clear("filters")
        type("filters", "in:camera size:>100mb")

        // How a search is meant, and the order of what it finds.
        clear("options")
        type("options", "report")
        menu("options", "Search options…")
        shot("options-sheet")
        touch("options-names", text("Names"))
        answered()
        shot("options-names")
        touch("options-newest", text("Newest"))
        answered()
        shot("options-newest")
        back()
        shot("options-done")
        // (One after the other: a search that another overtakes is given up.)
        model.setMode(SearchMode.ALL)
        answered()
        model.setOrder(Order.RELEVANCE)
        answered()

        // What is opened comes first the next time.
        clear("rank")
        type("rank", "annual report")
        val second = files()[1].name
        touch("rank-open", text(second))
        shot("rank-opened")
        clear("again")
        type("again", "annual report")
        check(files().first().name == second) { "$second was opened, and does not lead" }
        place("again-first", text(second))

        // Several at once, and what can be done with them.
        clear("several")
        type("several", "invoice")
        val chosen = files().take(3).map { it.name }
        hold("chosen-hold", text(chosen[0]))
        shot("chosen-1")
        touch("chosen-touch-2", text(chosen[1]))
        shot("chosen-2")
        touch("chosen-touch-3", text(chosen[2]))
        shot("chosen-3")
        place("chosen-share", described("Share"))
        place("chosen-delete", described("Delete"))
        touch("chosen-more", described("More"))
        shot("chosen-menu")
        touch("chosen-line", text("Copy paths"))
        shot("chosen-copied")

        // Searches to come back to: one is kept, the others are remembered.
        touch("star", described("Keep this search"))
        shot("saved")
        clear("recall")
        place("recall-saved", text("invoice"))
        touch("recall-touch", text("pastel de nata"))
        answered()
        shot("recall-again")

        // What is indexed, and what is in the index.
        menu("folders", "Folders…")
        shot("folders")
        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        compose.mainClock.advanceTimeBy(1000)
        shot("folders-more")
        place("folders-inside", text("Search inside files"))
        place("folders-pictures", text("Read text in pictures and scans"))
        back()
        menu("facts", "Index…")
        shot("facts")
        place("facts-changes", text("Changes are noticed"))
        back()

        // By day.
        clear("light")
        RuntimeEnvironment.setQualifiers("+notnight")
        scenario.recreate()
        settle()
        shot("light-start")
        type("light", "lisbon")

        writeIndex()
    }

    /** Open the engine as the app does, but for who reads the pictures. */
    private fun open() {
        // Documents are read, and pages drawn, in the program for that: on
        // a computer it is where the build left it.
        val worker = File(System.getProperty("anything.worker")!!)
        val opened = Engine.open(File(app.noBackupFilesDir, "engine"), TesseractReader(), worker)
        engine = opened
        // The app's own engine is this one from here on (AnythingApp.engine()).
        AnythingApp::class.java.getDeclaredField("opened").apply { isAccessible = true }.set(app, opened)
        opened.addRoot(storage.path)
        for (private in listOf("Android/data", "Android/obb")) {
            val folder = File(storage, private)
            if (folder.isDirectory) opened.excludeFolder(folder.path)
        }
    }

    /** What the video needs to know of the pictures: their files, and where things are in them. */
    private fun writeIndex() {
        val first = ImageIO.read(File(out, pictures.values.first()["file"]!!.let { (it as JsonPrimitive).content }))
        val index = JsonObject(
            mapOf(
                "width" to JsonPrimitive(first.width),
                "height" to JsonPrimitive(first.height),
                "density" to JsonPrimitive(RuntimeEnvironment.getApplication().resources.displayMetrics.density),
                "files" to JsonPrimitive(state.status.entries),
                // The time of day, for the clock of the phone: the newest files are of today.
                "clock" to JsonPrimitive(SimpleDateFormat("h:mm", Locale.US).format(Date())),
                "found" to JsonObject(found),
                "pictures" to JsonObject(pictures),
                "places" to JsonObject(places),
            ),
        )
        File(out, "pictures.json").writeText(index.toString())
    }
}

/**
 * Text recognition by Tesseract, as a program beside the tests: what
 * stands in for ML Kit on a computer, where ML Kit does not run.
 */
class TesseractReader : PageReader {
    override val name = "Tesseract"
    override val languages = listOf("eng")

    override fun read(pixels: ByteArray, width: Int, height: Int, languages: String): String {
        val page = File.createTempFile("page", ".pgm")
        try {
            page.outputStream().use {
                it.write("P5\n$width $height\n255\n".toByteArray())
                it.write(pixels, 0, width * height)
            }
            val tesseract = ProcessBuilder("tesseract", page.path, "-", "-l", "eng", "tsv")
                .redirectError(File("/dev/null"))
                .apply { environment()["OMP_THREAD_LIMIT"] = "1" }
                .start()
            val table = tesseract.inputStream.bufferedReader().readLines()
            check(tesseract.waitFor() == 0) { "tesseract failed" }
            // level, page, block, paragraph, line, word, left, top, width, height, confidence, text
            val words = PageReader.Words()
            var line = ""
            for (row in table.drop(1)) {
                val cells = row.split('\t')
                if (cells.size < 12 || cells[0] != "5") continue
                val of = cells.subList(2, 5).joinToString(".")
                if (line.isNotEmpty() && of != line) words.endOfLine()
                line = of
                words.word(cells[6].toInt(), cells[7].toInt(), cells[8].toInt(), cells[9].toInt(), cells[11])
            }
            if (line.isNotEmpty()) words.endOfLine()
            return words.toString()
        } finally {
            page.delete()
        }
    }
}
