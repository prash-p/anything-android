package io.github.prashp.anything.engine

/**
 * Reads the words in a picture: text recognition, which the engine has
 * not got and the app brings along.
 *
 * The engine draws the page of a scanned document or decodes a
 * photograph, and asks for its words on threads of its own, several at a
 * time. [read] is called from native code by its name.
 */
interface PageReader {
    /** For people: "ML Kit". */
    val name: String

    /** What it reads, as it calls it; what it reads when nothing is asked for comes first. */
    val languages: List<String>

    /**
     * The words of a grey picture: [pixels] holds [width] × [height]
     * bytes, rows from the top. [languages] are those of this reader to
     * read in, separated by commas.
     *
     * The answer has a line for each word, `w <left> <top> <width>
     * <height> <the word>` with the numbers in pixels of the picture, and
     * a line `l` after each line of words (see [Words]). An exception is
     * a page that could not be read.
     */
    fun read(pixels: ByteArray, width: Int, height: Int, languages: String): String

    /** Writes the answer of [read]. */
    class Words {
        private val text = StringBuilder()

        fun word(left: Int, top: Int, width: Int, height: Int, word: String) {
            // One word to a line: a line break in it would be the end of it.
            val clean = word.replace('\n', ' ').replace('\r', ' ').trim()
            if (clean.isNotEmpty()) text.append("w $left $top $width $height $clean\n")
        }

        fun endOfLine() {
            text.append("l\n")
        }

        override fun toString(): String = text.toString()
    }
}
