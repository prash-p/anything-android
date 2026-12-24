package io.github.prashp.anything

import io.github.prashp.anything.engine.SearchMode
import java.io.File
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A search to come back to: its text and how it was meant, so that coming
 * back to it finds what it found.
 */
@Serializable
data class KeptSearch(
    val text: String,
    val mode: SearchMode = SearchMode.ALL,
    @SerialName("match_case") val matchCase: Boolean = false,
    @SerialName("whole_word") val wholeWord: Boolean = false,
    val regex: Boolean = false,
    /** The kind of file it was narrowed down to. */
    val kind: Kind = Kind.ALL,
) {
    /** Typing on from this search comes to [other]: "rep" to "report". */
    fun leadsTo(other: KeptSearch): Boolean =
        copy(text = "") == other.copy(text = "") && other.text.startsWith(text)
}

/**
 * Searches to come back to: the recent ones, which the app remembers by
 * itself, and the saved ones, which the user asked it to keep. As in the
 * desktop program.
 *
 * The app searches while the user types, so nobody ever says "this is my
 * search". It is taken to be one when something is done with a result
 * (firmly), or when it has stood for a moment with results on the screen
 * (tentatively: typing on from there replaces it, so that "rep", "repo"
 * and "report" do not each become a search of their own).
 *
 * Kept in [file], if there is one, and written at every change.
 */
class Searches(private val file: File? = null) {
    @Serializable
    private data class Stored(val saved: List<KeptSearch> = emptyList(), val recent: List<KeptSearch> = emptyList())

    /** The saved ones, in the order they were saved. */
    var saved: List<KeptSearch> = emptyList()
        private set

    /** The recent ones, the newest first. */
    var recent: List<KeptSearch> = emptyList()
        private set

    /** The newest of the recent ones only stood for a while. */
    private var tentative = false

    init {
        val stored = file?.takeIf { it.isFile }?.let { runCatching { json.decodeFromString(Stored.serializer(), it.readText()) }.getOrNull() }
        if (stored != null) {
            saved = stored.saved
            recent = stored.recent.take(MAX_RECENT)
        }
    }

    fun isSaved(search: KeptSearch): Boolean = search.trimmed() in saved

    /** This was searched for. [firm]: something was done with a result. */
    fun remember(search: KeptSearch, firm: Boolean) {
        val search = search.trimmed()
        if (search.text.isEmpty()) return
        val before = recent
        // What was typed on the way here is not a search of its own.
        if (tentative && recent.firstOrNull()?.leadsTo(search) == true) recent = recent.drop(1)
        if (search in saved) {
            // It is kept already, and not listed twice.
            tentative = false
        } else {
            recent = (listOf(search) + (recent - search)).take(MAX_RECENT)
            tentative = !firm
        }
        if (recent != before) store()
    }

    /** Keep this search if it is not kept, and the other way round. Returns whether it is kept now. */
    fun toggleSaved(search: KeptSearch): Boolean {
        val search = search.trimmed()
        if (search.text.isEmpty()) return false
        if (search in saved) {
            // It was searched for all the same: it becomes the newest of the recent ones.
            saved = saved - search
            recent = (listOf(search) + recent).take(MAX_RECENT)
            tentative = false
        } else {
            if (recent.firstOrNull() == search) tentative = false
            recent = recent - search
            saved = saved + search
        }
        store()
        return search in saved
    }

    /** Forget one recent search. */
    fun forget(search: KeptSearch) {
        val at = recent.indexOf(search)
        if (at < 0) return
        recent = recent - search
        if (at == 0) tentative = false
        store()
    }

    /** Forget all recent searches. The saved ones stay. */
    fun forgetRecent() {
        tentative = false
        if (recent.isNotEmpty()) {
            recent = emptyList()
            store()
        }
    }

    private fun KeptSearch.trimmed() = copy(text = text.trim())

    private fun store() {
        val file = file ?: return
        quietly {
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(Stored.serializer(), Stored(saved, recent)))
        }
    }

    private companion object {
        /** How many recent searches are kept. */
        const val MAX_RECENT = 50
        val json = Json { ignoreUnknownKeys = true }
    }
}
