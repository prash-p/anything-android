package io.github.prashp.anything

import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import io.github.prashp.anything.engine.PageReader

/**
 * Text recognition with ML Kit, whose recogniser and model are part of
 * the app: nothing is downloaded and no picture leaves the device.
 *
 * It reads Latin script, whatever the language. The recognisers for
 * Chinese, Devanagari, Japanese and Korean are libraries of their own and
 * are not in the app.
 */
class MlKitReader : PageReader {
    override val name = "ML Kit"
    override val languages = listOf("Latin")

    /** Made when the first picture is read; it may be asked from several threads. */
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    override fun read(pixels: ByteArray, width: Int, height: Int, languages: String): String {
        val picture = nv21(pixels, width, height) ?: return ""
        val image = InputImage.fromByteArray(picture.bytes, picture.width, picture.height, 0, InputImage.IMAGE_FORMAT_NV21)
        // The engine's thread waits for the answer.
        val text = Tasks.await(recognizer.process(image))
        val words = PageReader.Words()
        for (block in text.textBlocks) {
            for (line in block.lines) {
                for (element in line.elements) {
                    val box = element.boundingBox ?: line.boundingBox ?: continue
                    words.word(box.left, box.top, box.width(), box.height(), element.text)
                }
                words.endOfLine()
            }
        }
        return words.toString()
    }

    /** A picture as ML Kit takes it without a copy four times its size. */
    class Nv21(val bytes: ByteArray, val width: Int, val height: Int)

    companion object {
        /**
         * A grey picture as NV21, the form in which cameras deliver
         * theirs: the grey values, then colour at half the resolution,
         * which is "none" here. Its sides are even, at the cost of a last
         * column or row. Null for a picture too small to have any.
         */
        fun nv21(pixels: ByteArray, width: Int, height: Int): Nv21? {
            val w = width and 1.inv()
            val h = height and 1.inv()
            if (w < 2 || h < 2 || pixels.size < width.toLong() * height) return null
            val bytes = ByteArray(w * h + w * h / 2)
            if (w == width) {
                System.arraycopy(pixels, 0, bytes, 0, w * h)
            } else {
                for (row in 0 until h) System.arraycopy(pixels, row * width, bytes, row * w, w)
            }
            bytes.fill(128.toByte(), fromIndex = w * h)
            return Nv21(bytes, w, h)
        }
    }
}
