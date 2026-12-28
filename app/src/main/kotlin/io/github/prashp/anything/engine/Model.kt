package io.github.prashp.anything.engine

import java.nio.ByteBuffer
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
    /** It can be shown as it looks: a PDF, or a picture. */
    val paged: Boolean = false,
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
    /** Documents are read in a process of their own: one that breaks it does the app no harm. */
    @SerialName("reads_apart") val readsApart: Boolean = false,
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

/** What there is to say of a page that was drawn. */
@Serializable
data class PageInfo(
    /** Pages of the document; 1 for most pictures. */
    val pages: Int = 1,
    val width: Int = 0,
    val height: Int = 0,
    /**
     * The places on the page that show a match, with a box for every line
     * each is on: left, top, width and height in [UNITS] of the page.
     */
    val spots: List<List<List<Int>>> = emptyList(),
    /** The matches of the text on this page: the number of each among all, and which of [spots] shows it. */
    val matches: List<List<Int>> = emptyList(),
    /** The page that each match of the text is on, counted from 0. */
    @SerialName("match_pages") val matchPages: List<Int> = emptyList(),
) {
    companion object {
        /** The width and the height of a page, as positions on it are counted. */
        const val UNITS = 10_000f
    }
}

/** A page of a document as it looks: [pixels] are for a bitmap of [info]'s size, red, green, blue and opacity. */
class DrawnPage(val info: PageInfo, val pixels: ByteBuffer)

/** A search with a name, to narrow whatever is searched for down with a touch. */
@Serializable
data class Filter(
    val name: String,
    val search: String,
    /** What the search language does not understand of it. */
    val problems: List<String> = emptyList(),
)

/** What to do about names that are taken in the folder that files are moved to. */
enum class TakenAnswer(internal val word: String) {
    SKIP("skip"),

    /** What has the name in the folder goes into the bin. */
    REPLACE("replace"),
    KEEP_BOTH("keep_both"),
}

@Serializable
data class TakenName(val name: String, @SerialName("is_dir") val isDir: Boolean = false)

/** What moving would do, before anything is done. */
@Serializable
data class MovePlan(
    val folder: String,
    /** How many can go. */
    val count: Int = 0,
    /** Those of them whose names something in the folder has. */
    val taken: List<TakenName> = emptyList(),
    /** In the folder already. */
    val here: Int = 0,
    val gone: Int = 0,
    /** Folders that would have to go into themselves. */
    @SerialName("into_itself") val intoItself: Int = 0,
)

/** What became of a move. */
@Serializable
data class MoveReport(
    val folder: String,
    val moved: Int = 0,
    /** Where it was and where it is, if it was one. */
    val only: List<String>? = null,
    /** What made room, and is in the bin. */
    val replaced: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    /** Why the first of those that failed did. */
    val reason: String? = null,
    /** Not begun, because the user said stop. */
    val left: Int = 0,
    val here: Int = 0,
    val gone: Int = 0,
    @SerialName("into_itself") val intoItself: Int = 0,
)

/** What became of a move that was taken back. */
@Serializable
data class BackReport(
    val back: Int = 0,
    val only: List<String>? = null,
    /** What had made room, and is still in the bin. */
    @SerialName("put_away") val putAway: Int = 0,
    val gone: Int = 0,
    /** Something else has their names where they were. */
    val taken: Int = 0,
    val failed: Int = 0,
    val reason: String? = null,
    val stopped: Int = 0,
    /** Some of it can be taken back yet. */
    val more: Boolean = false,
)

/** How far a move has come. */
@Serializable
data class MoveProgress(
    /** Which of them it is at, counted from one. */
    val at: Int = 0,
    val total: Int = 0,
    /** To another volume, which takes its time. */
    val copying: Boolean = false,
    val name: String = "",
)

/** Something in the bin. */
@Serializable
data class BinItem(
    /** Which one it is: its path in the bin. */
    val id: String,
    val name: String,
    /** The folder it was in. */
    val dir: String,
    @SerialName("is_dir") val isDir: Boolean = false,
    val size: Long = 0,
    /** In seconds since 1970. Null when nobody knows any more. */
    val deleted: Long? = null,
)

/** What became of files that went into the bin, or came out of it. */
@Serializable
data class BinReport(
    /** Where each was, and where it is now. */
    val done: List<List<String>> = emptyList(),
    val failed: Int = 0,
    val reason: String? = null,
)
