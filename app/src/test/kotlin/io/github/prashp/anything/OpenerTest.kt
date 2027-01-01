package io.github.prashp.anything

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import io.github.prashp.anything.engine.SearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What another app is told when a result is handed to it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class OpenerTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val letter = SearchResult(id = 1, name = "Letter.docx", dir = "/storage/emulated/0/Documents")
    private val budget = SearchResult(id = 2, name = "Budget.xlsx", dir = "/storage/emulated/0/Documents")

    private val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
    private val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    private fun started(): Intent = shadowOf(app).nextStartedActivity

    private fun uriOf(result: SearchResult): Uri =
        Uri.parse("content://${app.packageName}.files/storage/emulated/0/Documents/${result.name}")

    @Test
    fun anOpenedFileMayBeWrittenByTheAppThatOpensIt() {
        assertTrue(Opener.open(app, letter))
        val view = started()
        assertEquals(Intent.ACTION_VIEW, view.action)
        assertEquals(uriOf(letter), view.data)
        assertEquals(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            view.type,
        )
        // An editor saves into the file that was found, and not into a copy of it.
        assertEquals(read or write, view.flags and (read or write))
    }

    @Test
    fun aSharedFileIsOnlyRead() {
        assertTrue(Opener.share(app, letter))
        val one = started().let { it.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) ?: it }
        assertEquals(Intent.ACTION_SEND, one.action)
        assertEquals(uriOf(letter), one.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals(read, one.flags and (read or write))

        assertTrue(Opener.share(app, listOf(letter, budget)))
        val several = started().let { it.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) ?: it }
        assertEquals(Intent.ACTION_SEND_MULTIPLE, several.action)
        assertEquals(
            listOf(uriOf(letter), uriOf(budget)),
            several.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java),
        )
        assertEquals(read, several.flags and (read or write))
    }
}
