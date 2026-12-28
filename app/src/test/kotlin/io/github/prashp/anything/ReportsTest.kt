package io.github.prashp.anything

import androidx.test.core.app.ApplicationProvider
import io.github.prashp.anything.engine.BackReport
import io.github.prashp.anything.engine.BinReport
import io.github.prashp.anything.engine.MovePlan
import io.github.prashp.anything.engine.MoveReport
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the app says when files were moved, deleted or put back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ReportsTest {
    private val reports = Reports(ApplicationProvider.getApplicationContext<android.app.Application>().resources)
    private val from = "/storage/1A2B-3C4D/Letters"
    private val to = "/storage/1A2B-3C4D/Old"
    private val there = Storage.displayPath(to)

    @Test
    fun oneThatWasMovedIsNamed() {
        val one = MoveReport(to, moved = 1, only = listOf("$from/a.txt", "$to/a.txt"))
        assertEquals("“a.txt” moved to $there", reports.moved(one))
        assertEquals("“a.txt” moved to $there as “a (2).txt”", reports.moved(one.copy(only = listOf("$from/a.txt", "$to/a (2).txt"))))
    }

    @Test
    fun whatBecameOfTheOthersIsSaidAsWell() {
        assertEquals("7 items moved to $there", reports.moved(MoveReport(to, moved = 7)))
        assertEquals(
            "7 items moved to $there (2 could not be moved, 1 left where they were, 3 there already). No space left",
            reports.moved(MoveReport(to, moved = 7, failed = 2, skipped = 1, here = 3, reason = "No space left")),
        )
        assertEquals("Nothing was moved (1 cannot be moved into itself)", reports.nothingToMove(MovePlan(to, intoItself = 1)))
    }

    @Test
    fun aMoveThatWasTakenBack() {
        assertEquals(
            "“a.txt” is back in ${Storage.displayPath(from)}",
            reports.movedBack(BackReport(back = 1, only = listOf("$to/a (2).txt", "$from/a.txt"))),
        )
        assertEquals(
            "3 items are back where they were (1 whose names are taken there now)",
            reports.movedBack(BackReport(back = 3, taken = 1)),
        )
        assertEquals("Nothing was moved back (2 no longer there)", reports.movedBack(BackReport(gone = 2)))
    }

    @Test
    fun whatWentIntoTheBinAndCameOutOfIt() {
        val pair = listOf("$from/a.txt", "/storage/1A2B-3C4D/.AnythingBin/files/a.txt")
        assertEquals("“a.txt” is in the bin", reports.deleted(BinReport(done = listOf(pair))))
        assertEquals("2 items are in the bin", reports.deleted(BinReport(done = listOf(pair, pair))))
        assertEquals("“a.txt” is back", reports.restored(BinReport(done = listOf(pair.reversed()))))
        assertEquals(
            "“a.txt” is in the bin. 2 items are where they were. Permission denied",
            reports.deleted(BinReport(done = listOf(pair), failed = 2, reason = "Permission denied")),
        )
        assertEquals("a.txt: Permission denied", reports.deleted(BinReport(failed = 1, reason = "a.txt: Permission denied")))
    }
}
