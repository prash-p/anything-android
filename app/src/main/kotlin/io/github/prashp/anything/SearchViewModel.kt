package io.github.prashp.anything

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.prashp.anything.engine.Correction
import io.github.prashp.anything.engine.Engine
import io.github.prashp.anything.engine.EngineStatus
import io.github.prashp.anything.engine.Preview
import io.github.prashp.anything.engine.SearchRequest
import io.github.prashp.anything.engine.SearchResult
import io.github.prashp.anything.engine.SortKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A kind of file to narrow a search down to: the chips under the search box. */
enum class Kind(val label: Int, val filter: String) {
    ALL(R.string.kind_all, ""),
    DOCUMENTS(R.string.kind_documents, "type:document"),
    IMAGES(R.string.kind_images, "type:image"),
    AUDIO(R.string.kind_audio, "type:audio"),
    VIDEO(R.string.kind_video, "type:video"),
    ARCHIVES(R.string.kind_archives, "type:archive"),
    FOLDERS(R.string.kind_folders, "folder:"),
}

/** The order of the results. */
enum class Order(val label: Int, val key: SortKey, val reverse: Boolean) {
    RELEVANCE(R.string.order_relevance, SortKey.RELEVANCE, false),
    NEWEST(R.string.order_newest, SortKey.MODIFIED, true),
    NAME(R.string.order_name, SortKey.NAME, false),
    LARGEST(R.string.order_largest, SortKey.SIZE, true),
}

/** The results that are on the screen. */
data class Results(
    /** The search they are the results of. */
    val request: SearchRequest = SearchRequest(),
    val total: Int = 0,
    val nameHits: Int = 0,
    val contentHits: Int = 0,
    val elapsedMicros: Long = 0,
    val warnings: List<String> = emptyList(),
    val corrections: List<Correction> = emptyList(),
    /** The first of all results; more are fetched as the list is scrolled. */
    val rows: List<SearchResult> = emptyList(),
) {
    val complete: Boolean get() = rows.size >= total
}

data class SearchUiState(
    /** The user has allowed the files to be read. */
    val access: Boolean = false,
    /** The index is open. */
    val ready: Boolean = false,
    /** Why it could not be opened. */
    val failure: String? = null,
    val query: String = "",
    val kind: Kind = Kind.ALL,
    val order: Order = Order.RELEVANCE,
    /** Null until the first search has come back. */
    val results: Results? = null,
    val status: EngineStatus = EngineStatus(),
    /** The folders that are indexed. */
    val roots: List<String> = emptyList(),
    val readsContents: Boolean = true,
    /** The result whose text is shown, and the text once it is there. */
    val previewOf: SearchResult? = null,
    val preview: Preview? = null,
)

class SearchViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as AnythingApp
    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var engine: Engine? = null

    /** Counts the searches: an answer to another one than the last is dropped. */
    private var asked = 0

    /** The state of the index that the results on the screen are of. */
    private var shownChanges = -1L

    /** The screen is shown: see whether the files may be read by now. */
    fun checkAccess() {
        val access = Storage.hasAccess(app)
        _state.update { it.copy(access = access) }
        if (access && engine == null && _state.value.failure == null) open()
    }

    private fun open() {
        viewModelScope.launch {
            val opened = withContext(Dispatchers.IO) { runCatching { app.engine() } }
            opened.onSuccess {
                engine = it
                _state.update { state -> state.copy(ready = true) }
                refreshSettings()
                search()
            }.onFailure { error ->
                _state.update { it.copy(failure = error.message ?: error.toString()) }
            }
        }
    }

    fun setQuery(query: String) {
        if (query == _state.value.query) return
        _state.update { it.copy(query = query) }
        search()
    }

    fun setKind(kind: Kind) {
        _state.update { it.copy(kind = kind) }
        search()
    }

    fun setOrder(order: Order) {
        _state.update { it.copy(order = order) }
        search()
    }

    /** Search for what the search box says, in the words of a correction or not. */
    private fun request(state: SearchUiState): SearchRequest {
        // With nothing typed there is nothing to be relevant to: the
        // newest files first, which is what one mostly came for.
        val order = if (state.query.isBlank() && state.order == Order.RELEVANCE) Order.NEWEST else state.order
        return SearchRequest(
            text = state.query,
            filter = state.kind.filter,
            sort = order.key,
            reverse = order.reverse,
        )
    }

    /**
     * Ask the engine. Every search is its own job: the engine makes a
     * search that is running give up as soon as the next one is asked, so
     * none waits for the one before it.
     */
    private fun search(keep: Int = Engine.PAGE) {
        val engine = engine ?: return
        val request = request(_state.value)
        val mine = ++asked
        viewModelScope.launch {
            val changes = withContext(Dispatchers.IO) { runCatching { engine.status().changes }.getOrDefault(-1) }
            val page = withContext(Dispatchers.IO) {
                runCatching { engine.search(request, 0, keep.coerceIn(Engine.PAGE, MAX_KEPT)) }
            }
            if (mine != asked) return@launch
            page.onSuccess { found ->
                found ?: return@onSuccess
                shownChanges = changes
                _state.update {
                    it.copy(
                        results = Results(
                            request = request,
                            total = found.total,
                            nameHits = found.nameHits,
                            contentHits = found.contentHits,
                            elapsedMicros = found.elapsedMicros,
                            warnings = found.warnings,
                            corrections = found.corrections,
                            rows = found.results,
                        ),
                    )
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(results = Results(request = request, warnings = listOf(error.message ?: error.toString())))
                }
            }
        }
    }

    /** The end of the list is near: fetch the results that follow. */
    fun loadMore() {
        val engine = engine ?: return
        val shown = _state.value.results ?: return
        if (shown.complete || loadingMore) return
        loadingMore = true
        val mine = asked
        viewModelScope.launch {
            val more = withContext(Dispatchers.IO) {
                runCatching { engine.search(shown.request, shown.rows.size, Engine.PAGE) }.getOrNull()
            }
            loadingMore = false
            if (mine != asked || more == null) return@launch
            _state.update { state ->
                val results = state.results
                if (results == null || results.request != shown.request || results.rows.size != more.offset) {
                    state
                } else {
                    state.copy(results = results.copy(total = more.total, rows = results.rows + more.results))
                }
            }
        }
    }

    private var loadingMore = false

    /**
     * Follow what the engine is doing for as long as the caller is there
     * (the screen is shown). When the index changed, the search on the
     * screen is asked again, so results appear as files are read.
     */
    suspend fun followStatus() {
        while (viewModelScope.isActive) {
            val engine = engine
            if (engine != null) {
                val status = withContext(Dispatchers.IO) { runCatching { engine.status() }.getOrNull() }
                if (status != null) {
                    _state.update { it.copy(status = status) }
                    if (status.changes != shownChanges && shownChanges != -1L) {
                        search(keep = _state.value.results?.rows?.size ?: Engine.PAGE)
                    }
                }
            }
            delay(if (_state.value.status.busy || engine == null) 500 else 2000)
        }
    }

    fun rescan() {
        val engine = engine ?: return
        viewModelScope.launch(Dispatchers.IO) { quietly { engine.rescan() } }
    }

    fun setReadsContents(read: Boolean) {
        val engine = engine ?: return
        _state.update { it.copy(readsContents = read) }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { quietly { engine.setReadsContents(read) } }
            refreshSettings()
        }
    }

    private suspend fun refreshSettings() {
        val engine = engine ?: return
        val (roots, reads) = withContext(Dispatchers.IO) {
            runCatching { engine.roots() to engine.readsContents() }.getOrDefault(emptyList<String>() to true)
        }
        _state.update { it.copy(roots = roots, readsContents = reads) }
    }

    /** A result was opened, shared or shown in its folder. */
    fun used(result: SearchResult) {
        val engine = engine ?: return
        viewModelScope.launch(Dispatchers.IO) { quietly { engine.recordUse(result.id) } }
    }

    /** Show the text of a result as the index has it. */
    fun showText(result: SearchResult) {
        val engine = engine ?: return
        _state.update { it.copy(previewOf = result, preview = null) }
        viewModelScope.launch {
            val preview = withContext(Dispatchers.IO) { runCatching { engine.preview(result.id) }.getOrNull() }
            _state.update {
                if (it.previewOf?.id == result.id) it.copy(preview = preview ?: Preview(text = "")) else it
            }
        }
    }

    fun closeText() {
        _state.update { it.copy(previewOf = null, preview = null) }
    }

    private companion object {
        /** A search that is asked again keeps at most this many results on the screen. */
        const val MAX_KEPT = 500
    }
}
