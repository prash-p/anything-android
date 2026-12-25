package io.github.prashp.anything

import io.github.prashp.anything.engine.PageReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MlKitReaderTest {
    @Test
    fun aGreyPictureBecomesOneWithoutColourAndWithEvenSides() {
        // 4 × 2: as it is, and colour that says "none" after it.
        val even = MlKitReader.nv21(ByteArray(8) { it.toByte() }, 4, 2)!!
        assertEquals(4 to 2, even.width to even.height)
        assertEquals(listOf<Byte>(0, 1, 2, 3, 4, 5, 6, 7, -128, -128, -128, -128), even.bytes.toList())

        // 3 × 3: the last column and the last row are let go.
        val odd = MlKitReader.nv21(ByteArray(9) { (it + 1).toByte() }, 3, 3)!!
        assertEquals(2 to 2, odd.width to odd.height)
        assertEquals(listOf<Byte>(1, 2, 4, 5, -128, -128), odd.bytes.toList())

        // A page as large as the engine draws them.
        val page = MlKitReader.nv21(ByteArray(2481 * 3425) { 77 }, 2481, 3425)!!
        assertEquals(2480 * 3424 * 3 / 2, page.bytes.size)
        assertTrue(page.bytes.take(2480 * 3424).all { it == 77.toByte() })

        assertNull(MlKitReader.nv21(ByteArray(5), 1, 5))
        assertNull(MlKitReader.nv21(ByteArray(3), 4, 2))
    }

    @Test
    fun wordsAreWrittenOneToALine() {
        val words = PageReader.Words().apply {
            word(1, 2, 3, 4, "two\nlines")
            word(5, 6, 7, 8, "   ")
            endOfLine()
        }
        assertEquals("w 1 2 3 4 two lines\nl\n", words.toString())
    }
}
