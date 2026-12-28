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

    /**
     * [reader] reads the text of scans and pictures, or is null; its
     * languages are separated by commas. [worker] is the program that
     * documents are read in, or null.
     */
    @JvmStatic external fun open(
        dataDir: String,
        reader: PageReader?,
        readerName: String?,
        readerLanguages: String?,
        worker: String?,
    ): Long
    @JvmStatic external fun close(handle: Long)

    /** A page of results, or null when a later search took its place. */
    @JvmStatic external fun search(handle: Long, request: String, offset: Int, limit: Int): String?

    /** Another spelling of a search that found little, or null. */
    @JvmStatic external fun suggest(handle: Long, request: String, found: Int): String?

    /** A JSON array of paths that the app itself created, changed or deleted. */
    @JvmStatic external fun pathsChanged(handle: Long, paths: String)

    /** The text of a document, or null when the index has none for it. */
    @JvmStatic external fun preview(handle: Long, id: Long, maxBytes: Int): String?

    /**
     * A page as it looks: the length of what is said of it (four bytes,
     * the lowest first), that as JSON, and the pixels, four bytes each.
     */
    @JvmStatic external fun page(handle: Long, id: Long, page: Int, maxWidth: Int, maxHeight: Int): ByteArray

    @JvmStatic external fun filters(handle: Long): String
    @JvmStatic external fun setFilters(handle: Long, filters: String): String
    @JvmStatic external fun standardFilters(): String

    /** What the search language does not understand of a search: a JSON array. */
    @JvmStatic external fun filterProblems(search: String): String

    /** The beginning of a search for what is in a folder, or null when its name cannot be written in one. */
    @JvmStatic external fun searchIn(folder: String): String?

    // Moving and deleting. [volumes] is a JSON array of the places that have a bin.
    @JvmStatic external fun planMove(handle: Long, paths: String, folder: String): String
    @JvmStatic external fun carryOut(handle: Long, answer: String, volumes: String): String
    @JvmStatic external fun moveProgress(handle: Long): String?
    @JvmStatic external fun stopMoving(handle: Long)
    @JvmStatic external fun takeBack(handle: Long, volumes: String): String?
    @JvmStatic external fun delete(handle: Long, paths: String, volumes: String): String
    @JvmStatic external fun restore(handle: Long, ids: String, volumes: String): String
    @JvmStatic external fun bin(volumes: String): String
    @JvmStatic external fun deleteForGood(ids: String, volumes: String): Int
    @JvmStatic external fun expireBin(volumes: String): Int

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
