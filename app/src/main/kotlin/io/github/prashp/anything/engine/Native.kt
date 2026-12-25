package io.github.prashp.anything.engine

/**
 * The native methods of the engine (`native/src/jni.rs`). [Engine] is the
 * only caller: a handle is the address of the engine's session, and a call
 * with one that [close] has taken back would bring the app down.
 *
 * Whatever is more than a number or a string crosses as JSON. A failure
 * is a [RuntimeException] with the reason as its message.
 */
internal object Native {
    init {
        System.loadLibrary("anything_android")
    }

    /** [reader] reads the text of scans and pictures, or is null; its languages are separated by commas. */
    @JvmStatic external fun open(dataDir: String, reader: PageReader?, readerName: String?, readerLanguages: String?): Long
    @JvmStatic external fun close(handle: Long)

    /** A page of results, or null when a later search took its place. */
    @JvmStatic external fun search(handle: Long, request: String, offset: Int, limit: Int): String?

    /** Another spelling of a search that found little, or null. */
    @JvmStatic external fun suggest(handle: Long, request: String, found: Int): String?

    /** A JSON array of paths that the app itself created, changed or deleted. */
    @JvmStatic external fun pathsChanged(handle: Long, paths: String)

    /** The text of a document, or null when the index has none for it. */
    @JvmStatic external fun preview(handle: Long, id: Long, maxBytes: Int): String?

    @JvmStatic external fun status(handle: Long): String
    @JvmStatic external fun config(handle: Long): String
    @JvmStatic external fun setConfig(handle: Long, config: String)
    @JvmStatic external fun addRoot(handle: Long, path: String, readContents: Boolean): String
    @JvmStatic external fun removeRoot(handle: Long, path: String)
    @JvmStatic external fun excludeFolder(handle: Long, path: String): String
    @JvmStatic external fun includeFolder(handle: Long, path: String): Boolean
    @JvmStatic external fun rescan(handle: Long)
    @JvmStatic external fun recordUse(handle: Long, id: Long)
    @JvmStatic external fun waitIdle(handle: Long, timeoutMillis: Long): Boolean
    @JvmStatic external fun version(): String
}
