package io.github.prashp.anything.engine

import java.io.Closeable
import java.io.File
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The engine failed at something; the message says at what, for a person. */
class EngineException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/**
 * The search engine: the index kept in a folder of the app, and what goes
 * through the indexed folders and reads the files in the background.
 *
 * The calls block, some for as long as a search takes: none of them is for
 * the main thread. They may come from any thread. A search that is asked
 * while another one runs makes the other give up and return null.
 */
class Engine private constructor(private var handle: Long) : Closeable {
    /** Calls hold it for reading; [close] holds it for writing, so it waits for them. */
    private val lock = ReentrantReadWriteLock()

    private inline fun <T> call(block: (Long) -> T): T = lock.read {
        if (handle == 0L) throw EngineException("the engine is closed")
        try {
            block(handle)
        } catch (e: RuntimeException) {
            throw EngineException(e.message?.removePrefix("Rust error: ") ?: "the engine failed", e)
        }
    }

    /**
     * [limit] results of a search, from the one at [offset] on. Null when
     * a later search took its place. Asking for more results of the same
     * search does not search again.
     */
    fun search(request: SearchRequest, offset: Int = 0, limit: Int = PAGE): SearchPage? =
        call { Native.search(it, json.encodeToString(SearchRequest.serializer(), request), offset, limit) }
            ?.let { json.decodeFromString(SearchPage.serializer(), it) }

    /**
     * "Did you mean …?" for a search that found [found] results, which is
     * few. Asked once the results are on the screen: it searches again.
     * Null when no other spelling finds more, and when the next search is
     * asked first.
     */
    fun suggest(request: SearchRequest, found: Int): Suggestion? =
        call { Native.suggest(it, json.encodeToString(SearchRequest.serializer(), request), found) }
            ?.let { json.decodeFromString(Suggestion.serializer(), it) }

    /** The app itself created, changed or deleted these: their folders are looked at again at once. */
    fun pathsChanged(paths: List<String>) =
        call { Native.pathsChanged(it, JsonArray(paths.map(::JsonPrimitive)).toString()) }

    /** The text of a result with the words of the last search marked. */
    fun preview(id: Long, maxBytes: Int = 512 * 1024): Preview? =
        call { Native.preview(it, id, maxBytes) }
            ?.let { json.decodeFromString(Preview.serializer(), it) }

    fun status(): EngineStatus =
        json.decodeFromString(EngineStatus.serializer(), call { Native.status(it) })

    /** What is indexed and how. */
    fun settings(): IndexSettings {
        val config = config()
        return IndexSettings(
            roots = strings(config["roots"]),
            namesOnly = strings(config["names_only"]),
            excludedFolders = strings(config["excluded_folders"]),
            excludePatterns = strings(config["exclude"]),
            indexHidden = config["index_hidden"]?.jsonPrimitive?.booleanOrNull ?: false,
            readsContents = config["index_contents"]?.jsonPrimitive?.booleanOrNull ?: true,
            readsPictures = config["ocr"]?.jsonPrimitive?.booleanOrNull ?: true,
        )
    }

    /** The folders that are indexed. */
    fun roots(): List<String> = settings().roots

    /** The folders that are left out. */
    fun excludedFolders(): List<String> = settings().excludedFolders

    /** Whether the text inside files is read, or only their names. */
    fun readsContents(): Boolean = settings().readsContents

    fun setReadsContents(read: Boolean) = change("index_contents", JsonPrimitive(read))

    /** Read the text in scanned documents and pictures, or find them by name only. */
    fun setReadsPictures(read: Boolean) = change("ocr", JsonPrimitive(read))

    /** Index files and folders whose names begin with a dot as well, or not. */
    fun setIndexHidden(hidden: Boolean) = change("index_hidden", JsonPrimitive(hidden))

    /** The names and paths that are left out: `*.tmp`, `node_modules`, `/storage/emulated/0/tmp`. */
    fun setExcludePatterns(patterns: List<String>) =
        change("exclude", JsonArray(patterns.map(::JsonPrimitive)))

    /** Find the files of an indexed folder by name only, or read them. */
    fun setNamesOnly(root: String, namesOnly: Boolean) {
        val listed = strings(config()["names_only"])
        val changed = if (namesOnly) (listed + root).distinct() else listed - root
        if (changed != listed) change("names_only", JsonArray(changed.map(::JsonPrimitive)))
    }

    /** Index a folder. Returns its path as the engine writes it. */
    fun addRoot(path: String, readContents: Boolean = true): String =
        call { Native.addRoot(it, path, readContents) }

    fun removeRoot(path: String) = call { Native.removeRoot(it, path) }

    /** Leave a folder out, with everything in it. */
    fun excludeFolder(path: String): String = call { Native.excludeFolder(it, path) }

    fun includeFolder(path: String): Boolean = call { Native.includeFolder(it, path) }

    /** Go through all folders for changes now. */
    fun rescan() = call { Native.rescan(it) }

    /** A result was opened or shared: it is listed higher from now on. */
    fun recordUse(id: Long) = call { Native.recordUse(it, id) }

    /** Wait until nothing is being gone through or read. False when that took too long. */
    fun waitIdle(timeoutMillis: Long): Boolean = call { Native.waitIdle(it, timeoutMillis) }

    /** Stop the work in the background and write everything down. */
    override fun close() = lock.write {
        if (handle != 0L) {
            Native.close(handle)
            handle = 0
        }
    }

    // The settings are the engine's own (its `config.json`), with more in
    // them than this app shows. They are changed one at a time and
    // otherwise handed back as they came.
    private fun config(): JsonObject = json.parseToJsonElement(call { Native.config(it) }).jsonObject

    private fun change(key: String, value: JsonElement) {
        val changed = JsonObject(config() + (key to value))
        call { Native.setConfig(it, changed.toString()) }
    }

    private fun strings(element: JsonElement?): List<String> =
        (element as? JsonArray)?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()

    companion object {
        /** Results asked for at a time. */
        const val PAGE = 60

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        /**
         * Open the index kept in [dataDir], making it if there is none.
         * With a [reader], the text of scanned documents and of pictures
         * is read as well; without, they are found by their names.
         */
        fun open(dataDir: File, reader: PageReader? = null): Engine {
            dataDir.mkdirs()
            return try {
                Engine(Native.open(dataDir.absolutePath, reader, reader?.name, reader?.languages?.joinToString(",")))
            } catch (e: RuntimeException) {
                throw EngineException(e.message?.removePrefix("Rust error: ") ?: "cannot open the index", e)
            }
        }

        /** The version of the native library. */
        fun nativeVersion(): String = Native.version()
    }
}
