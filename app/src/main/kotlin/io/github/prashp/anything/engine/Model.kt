package io.github.prashp.anything.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Where a search looks for the words that say nothing else. */
@Serializable
enum class SearchMode {
    @SerialName("all") ALL,
    @SerialName("names") NAMES,
    @SerialName("contents") CONTENTS,
}

@Serializable
enum class SortKey {
    @SerialName("relevance") RELEVANCE,
    @SerialName("name") NAME,
    @SerialName("path") PATH,
    @SerialName("size") SIZE,
    @SerialName("modified") MODIFIED,
    @SerialName("type") TYPE,
}

/** A search, as it is asked of the engine. */
@Serializable
data class SearchRequest(
    /** What was typed. */
    val text: String = "",
    /** More of the search language that a result has to match as well (`type:image`). */
    val filter: String = "",
    val mode: SearchMode = SearchMode.ALL,
    @SerialName("match_case") val matchCase: Boolean = false,
    @SerialName("whole_word") val wholeWord: Boolean = false,
    val regex: Boolean = false,
    val sort: SortKey = SortKey.RELEVANCE,
    val reverse: Boolean = false,
)

/** Text with the parts of it that matched: ranges of [text], start and end. */
@Serializable
data class Excerpt(
    val text: String,
    val highlights: List<List<Int>> = emptyList(),
)

@Serializable
data class SearchResult(
    val id: Long,
    val name: String,
    /** The folder the entry is in. */
    val dir: String,
    @SerialName("is_dir") val isDir: Boolean = false,
    val size: Long = 0,
    /** Seconds since 1970. */
    val mtime: Long = 0,
    /** `folder`, `document`, `pdf`, `image`, … */
    val category: String = "other",
    @SerialName("by_name") val byName: Boolean = false,
    @SerialName("by_content") val byContent: Boolean = false,
    @SerialName("name_highlights") val nameHighlights: List<List<Int>> = emptyList(),
    /** Where the words are in the text, for a result found there. */
    val excerpt: Excerpt? = null,
) {
    val path: String
        get() = if (dir.endsWith("/")) dir + name else "$dir/$name"
}

/** A word of the search that was replaced because it found nothing. */
@Serializable
data class Correction(
    val typed: String,
    val used: List<String> = emptyList(),
    /** Not misspelt: found inside other words. */
    val inside: Boolean = false,
)

/** Some of the results of a search, and what is to be said about all of them. */
@Serializable
data class SearchPage(
    val total: Int = 0,
    @SerialName("name_hits") val nameHits: Int = 0,
    @SerialName("content_hits") val contentHits: Int = 0,
    @SerialName("elapsed_us") val elapsedMicros: Long = 0,
    val warnings: List<String> = emptyList(),
    val corrections: List<Correction> = emptyList(),
    val offset: Int = 0,
    val results: List<SearchResult> = emptyList(),
)

/** "Did you mean …?": another spelling of a search that finds more. */
@Serializable
data class Suggestion(
    /** The search with the doubtful words replaced, ready to be asked. */
    val text: String,
    val corrections: List<Correction> = emptyList(),
    /** How many results that search finds. */
    val hits: Int = 0,
)

/** What is indexed and how: the part of the engine's settings that the app shows. */
data class IndexSettings(
    /** The folders that are indexed. */
    val roots: List<String> = emptyList(),
    /** Those of them whose files are found by name only. */
    val namesOnly: List<String> = emptyList(),
    /** Folders that are left out, with everything in them. */
    val excludedFolders: List<String> = emptyList(),
    /** Names (`*.tmp`, `node_modules`) and paths that are left out. */
    val excludePatterns: List<String> = emptyList(),
    /** Files and folders whose names begin with a dot are indexed as well. */
    val indexHidden: Boolean = false,
    /** The text inside files is read; otherwise only names are found. */
    val readsContents: Boolean = true,
    /** The text in scanned documents and in pictures is read as well. */
    val readsPictures: Boolean = true,
)

/** What the engine is doing. */
@Serializable
data class EngineStatus(
    val busy: Boolean = false,
    /** The folder being gone through. */
    val scanning: String? = null,
    @SerialName("scanned_entries") val scannedEntries: Long = 0,
    /** Files and folders in the index. */
    val entries: Int = 0,
    val folders: Int = 0,
    @SerialName("content_pending") val contentPending: Int = 0,
    @SerialName("content_indexed") val contentIndexed: Int = 0,
    @SerialName("content_failed") val contentFailed: Int = 0,
    @SerialName("current_file") val currentFile: String? = null,
    @SerialName("files_read") val filesRead: Long = 0,
    val watch: String = "off",
    @SerialName("missing_roots") val missingRoots: List<String> = emptyList(),
    @SerialName("last_checked") val lastChecked: Long? = null,
    @SerialName("index_bytes") val indexBytes: Long = 0,
    @SerialName("index_error") val indexError: String? = null,
    /** Who reads the text in scans and pictures: "ML Kit (Latin)". Null: nobody can. */
    @SerialName("ocr_reader") val ocrReader: String? = null,
    /** Scans and pictures that have yet to be read. */
    @SerialName("ocr_waiting") val ocrWaiting: Int = 0,
    @SerialName("ocr_reading") val ocrReading: Boolean = false,
    @SerialName("ocr_pages_read") val ocrPagesRead: Long = 0,
    /** Another number whenever a search may find something else than before. */
    val changes: Long = 0,
) {
    /**
     * The folders are being gone through, and have been before: this is
     * looking for what changed, as at every start, and not the first time.
     */
    val catchingUp: Boolean get() = scanning != null && lastChecked != null
}

/** The text of a document as the index has it. */
@Serializable
data class Preview(
    val text: String,
    val highlights: List<List<Int>> = emptyList(),
    val truncated: Boolean = false,
    @SerialName("page_starts") val pageStarts: List<Int> = emptyList(),
)
