package io.github.prashp.anything

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RenameTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun aFileGetsAnotherNameInItsFolder() {
        val file = temp.newFile("draft.txt").apply { writeText("words") }
        assertEquals(Rename.Outcome.DONE, Rename.rename(file, "  final.txt "))
        assertFalse(file.exists())
        assertEquals("words", File(temp.root, "final.txt").readText())
        assertEquals(File(temp.root, "final.txt"), Rename.target(file, "  final.txt "))
    }

    @Test
    fun aFolderToo() {
        val folder = temp.newFolder("old")
        File(folder, "inside.txt").writeText("kept")
        assertEquals(Rename.Outcome.DONE, Rename.rename(folder, "new"))
        assertEquals("kept", File(temp.root, "new/inside.txt").readText())
    }

    @Test
    fun nothingIsOverwrittenAndNothingLeavesTheFolder() {
        val file = temp.newFile("a.txt")
        temp.newFile("b.txt").writeText("mine")
        assertEquals(Rename.Outcome.EXISTS, Rename.rename(file, "b.txt"))
        assertEquals("mine", File(temp.root, "b.txt").readText())
        for (name in listOf("", "   ", ".", "..", "sub/c.txt", "../c.txt")) {
            assertEquals(name, Rename.Outcome.INVALID, Rename.rename(file, name))
        }
        assertEquals(Rename.Outcome.UNCHANGED, Rename.rename(file, "a.txt"))
        assertTrue(file.exists())
    }

    @Test
    fun aFileThatIsGoneCannotBeRenamed() {
        assertEquals(Rename.Outcome.FAILED, Rename.rename(File(temp.root, "gone.txt"), "there.txt"))
    }
}
