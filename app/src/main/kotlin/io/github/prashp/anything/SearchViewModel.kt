package io.github.prashp.anything

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.prashp.anything.engine.Correction
import io.github.prashp.anything.engine.Engine
import io.github.prashp.anything.engine.EngineStatus
import io.github.prashp.anything.engine.IndexSettings
import io.github.prashp.anything.engine.Preview
import io.github.prashp.anything.engine.SearchMode
import io.github.prashp.anything.engine.SearchRequest
import io.github.prashp.anything.engine.SearchResult
import io.github.prashp.anything.engine.SortKey
import io.github.prashp.anything.engine.Suggestion
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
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
    /** Another number whenever [query] was set by something else than typing: the box takes it over. */
    val queryVersion: Int = 0,
    val kind: Kind = Kind.ALL,
    val order: Order = Order.RELEVANCE,
    /** Where words are looked for: names and text, names, or text. */
    val mode: SearchMode = SearchMode.ALL,
    val matchCase: Boolean = false,
    val wholeWord: Boolean = false,
    val regex: Boolean = false,
    /** Null until the first search has come back. */
    val results: Results? = null,
    /** "Did you mean …?" for the results on the screen. */
    val suggestion: Suggestion? = null,
    val status: EngineStatus = EngineStatus(),
    /** What is indexed and how. */
    val settings: IndexSettings = IndexSettings(),
    /** The searches that are kept, and the recent ones. */
    val saved: List<KeptSearch> = emptyList(),
    val recent: List<KeptSearch> = emptyList(),
    /** The results that are selected, in the order they were. Not empty: the screen is for choosing. */
    val selected: Map<Long, SearchResult> = emptyMap(),
    /** The result whose text is shown, and the text once it is there. */
    val previewOf: SearchResult? = null,
    val preview: Preview? = null,
) {
    /** The search on the screen as one to come back to. */
    val kept: KeptSearch
        get() = KeptSearch(query.trim(), mode, matchCase, wholeWord, regex, kind)

    val isSaved: Boolean get() = kept in saved

    /** The search is meant another way than the usual one. */
    val hasOptions: Boolean get() = mode != SearchMode.ALL || matchCase || wholeWord || regex
}

class SearchViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as AnythingApp
    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    /** Things to tell the user once: what could not be done, what was. */
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var engine: Engine? = null
    private val searches = Searches(File(app.filesDir, "searches.json"))

    /** Counts the searches: an answer to another one than the last is dropped. */
    private var asked = 0

    /** The state of the index that the results on the screen are of. */
    private var shownChanges = -1L

    /** Waits for a search to have stood for a while (see [Searches]). */
    private var standing: Job? = null

    private var loadingMore = false

    /** The service that keeps the app alive while a long indexing goes on was asked for. */
    private var serviceAsked = false

    init {
        _state.update { it.copy(saved = searches.saved, recent = searches.recent) }
    }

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
                quietly { CatchUpWorker.schedule(app) }
            }.onFailure { error ->
                _state.update { it.copy(failure = error.message ?: error.toString()) }
            }
        }
    }

    // ---- What is searched for -------------------------------------------

    /** The search box says something else. */
    fun setQuery(query: String) {
        if (query == _state.value.query) return
        _state.update { it.copy(query = query) }
        search()
    }

    /** Search for this, as if it had been typed: a suggestion, an example. */
    fun putQuery(query: String) {
        _state.update { it.copy(query = query, queryVersion = it.queryVersion + 1) }
        search()
    }

    /** Come back to a search, as it was meant. */
    fun comeBackTo(search: KeptSearch) {
        _state.update {
            it.copy(
                query = search.text,
                queryVersion = it.queryVersion + 1,
                mode = search.mode,
                matchCase = search.matchCase,
                wholeWord = search.wholeWord,
                regex = search.regex,
                kind = search.kind,
            )
        }
        search()
    }

    fun setKind(kind: Kind) = change { it.copy(kind = kind) }
    fun setOrder(order: Order) = change { it.copy(order = order) }
    fun setMode(mode: SearchMode) = change { it.copy(mode = mode) }
    fun setMatchCase(on: Boolean) = change { it.copy(matchCase = on) }
    fun setWholeWord(on: Boolean) = change { it.copy(wholeWord = on) }
    fun setRegex(on: Boolean) = change { it.copy(regex = on) }

    private fun change(how: (SearchUiState) -> SearchUiState) {
        _state.update(how)
        search()
    }

    private fun request(state: SearchUiState): SearchRequest {
        // With nothing typed there is nothing to be relevant to: the
        // newest files first, which is what one mostly came for.
        val order = if (state.query.isBlank() && state.order == Order.RELEVANCE) Order.NEWEST else state.order
        return SearchRequest(
            text = state.query,
            filter = state.kind.filter,
            mode = state.mode,
            matchCase = state.matchCase,
            wholeWord = state.wholeWord,
            regex = state.regex,
            sort = order.key,
            reverse = order.reverse,
        )
    }

    /**
     * Ask the engine. Every search is its own job: the engine makes a
     * search that is running give up as soon as the next one is asked, so
     * none waits for the one before it.
     */
    private fun search(keep: Int = Engine.PAGE, again: Boolean = false) {
        val engine = engine ?: return
        val request = request(_state.value)
        val mine = ++asked
        standing?.cancel()
        // What is selected is of the results that were on the screen.
        if (!again) _state.update { it.copy(selected = emptyMap()) }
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
                        // The one of the same search stays while it is asked again.
                        suggestion = if (again) it.suggestion else null,
                    )
                }
                if (again || request.text.isBlank()) return@onSuccess
                if (found.total > 0) standFor(mine)
                if (found.corrections.isEmpty() && found.total < SUGGEST_BELOW) suggest(mine, request, found.total)
            }.onFailure { error ->
                _state.update {
                    it.copy(results = Results(request = request, warnings = listOf(error.message ?: error.toString())))
                }
            }
        }
    }

    /** A search that stands for a moment with results is one to remember. */
    private fun standFor(mine: Int) {
        standing = viewModelScope.launch {
            delay(STANDS_AFTER_MILLIS)
            if (mine == asked) remember(firm = false)
        }
    }

    /** "Did you mean …?", once the results are on the screen. */
    private fun suggest(mine: Int, request: SearchRequest, found: Int) {
        val engine = engine ?: return
        viewModelScope.launch {
            val suggestion = withContext(Dispatchers.IO) { runCatching { engine.suggest(request, found) }.getOrNull() }
            if (mine == asked && suggestion != null) _state.update { it.copy(suggestion = suggestion) }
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

    // ---- Searches to come back to ---------------------------------------

    private fun remember(firm: Boolean) {
        searches.remember(_state.value.kept, firm)
        _state.update { it.copy(recent = searches.recent) }
    }

    /** Keep the search on the screen, or no longer. */
    fun toggleSaved() = toggleSaved(_state.value.kept)

    fun toggleSaved(search: KeptSearch) {
        searches.toggleSaved(search)
        _state.update { it.copy(saved = searches.saved, recent = searches.recent) }
    }

    fun forget(search: KeptSearch) {
        searches.forget(search)
        _state.update { it.copy(recent = searches.recent) }
    }

    fun forgetRecent() {
        searches.forgetRecent()
        _state.update { it.copy(recent = searches.recent) }
    }

    // ---- What the engine is doing ---------------------------------------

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
                        search(keep = _state.value.results?.rows?.size ?: Engine.PAGE, again = true)
                    }
                    keepAliveWhileIndexing(status)
                }
            }
            delay(if (_state.value.status.busy || engine == null) 500 else 2000)
        }
    }

    /**
     * Going through a phone for the first time takes longer than anybody
     * looks at it. While there is much to do, a service with a
     * notification keeps Android from stopping the app when it is left.
     */
    private fun keepAliveWhileIndexing(status: EngineStatus) {
        // Looking for changes at the start is over in seconds, and needs none.
        val much = status.busy && (
            (status.scanning != null && !status.catchingUp) ||
                status.contentPending >= IndexingService.WORTH_IT ||
                status.ocrWaiting >= IndexingService.WORTH_IT
            )
        if (much && !serviceAsked) {
            serviceAsked = true
            IndexingService.start(app)
        } else if (!status.busy) {
            serviceAsked = false
        }
    }

    fun rescan() {
        val engine = engine ?: return
        viewModelScope.launch(Dispatchers.IO) { quietly { engine.rescan() } }
    }

    // ---- What is indexed -------------------------------------------------

    private suspend fun refreshSettings() {
        val engine = engine ?: return
        val settings = withContext(Dispatchers.IO) { runCatching { engine.settings() }.getOrNull() } ?: return
        _state.update { it.copy(settings = settings) }
    }

    /** Change something about what is indexed, say so if it fails, and show how it is now. */
    private fun configure(how: (Engine) -> Unit) {
        val engine = engine ?: return
        viewModelScope.launch {
            val done = withContext(Dispatchers.IO) { runCatching { how(engine) } }
            done.onFailure { _messages.tryEmit(it.message ?: it.toString()) }
            refreshSettings()
        }
    }

    fun addFolder(path: String) = configure { it.addRoot(path) }
    fun removeFolder(path: String) = configure { it.removeRoot(path) }
    fun setNamesOnly(root: String, namesOnly: Boolean) = configure { it.setNamesOnly(root, namesOnly) }
    fun leaveOut(path: String) = configure { it.excludeFolder(path) }
    fun takeBackIn(path: String) = configure { it.includeFolder(path) }
    fun setIndexHidden(hidden: Boolean) = configure { it.setIndexHidden(hidden) }
    fun setReadsContents(read: Boolean) = configure { it.setReadsContents(read) }
    fun setReadsPictures(read: Boolean) = configure { it.setReadsPictures(read) }
    fun setExcludePatterns(patterns: List<String>) = configure { it.setExcludePatterns(patterns) }

    // ---- What is done with results --------------------------------------

    /** A result was opened, shared or shown in its folder. */
    fun used(result: SearchResult) = used(listOf(result))

    fun used(results: List<SearchResult>) {
        val engine = engine ?: return
        if (_state.value.query.isNotBlank()) remember(firm = true)
        viewModelScope.launch(Dispatchers.IO) { results.forEach { quietly { engine.recordUse(it.id) } } }
    }

    /** Select a result, or no longer. */
    fun toggleSelected(result: SearchResult) {
        _state.update {
            it.copy(selected = if (result.id in it.selected) it.selected - result.id else it.selected + (result.id to result))
        }
    }

    fun clearSelection() {
        _state.update { it.copy(selected = emptyMap()) }
    }

    /** Select all results that were fetched so far. */
    fun selectAll() {
        _state.update { state -> state.copy(selected = state.results?.rows.orEmpty().associateBy { it.id }) }
    }

    /**
     * Delete the selected files, for good: Android has no bin that takes
     * every kind of file. Folders are left alone.
     */
    fun deleteSelected() {
        val engine = engine ?: return
        val files = _state.value.selected.values.filter { !it.isDir }
        clearSelection()
        if (files.isEmpty()) return
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                val gone = files.filter { runCatching { File(it.path).delete() }.getOrDefault(false) }
                quietly { engine.pathsChanged(gone.map { it.path }) }
                gone
            }
            val failed = files.size - deleted.size
            _messages.tryEmit(
                if (failed == 0) {
                    app.resources.getQuantityString(R.plurals.deleted, deleted.size, deleted.size)
                } else {
                    app.resources.getQuantityString(R.plurals.not_deleted, failed, failed)
                },
            )
        }
    }

    /** Give a file or a folder another name. */
    fun rename(result: SearchResult, name: String) {
        val engine = engine ?: return
        clearSelection()
        viewModelScope.launch {
            val from = File(result.path)
            val outcome = withContext(Dispatchers.IO) {
                Rename.rename(from, name).also {
                    if (it == Rename.Outcome.DONE) {
                        quietly { engine.pathsChanged(listOf(from.path, Rename.target(from, name).path)) }
                    }
                }
            }
            when (outcome) {
                Rename.Outcome.DONE, Rename.Outcome.UNCHANGED -> Unit
                Rename.Outcome.INVALID -> _messages.tryEmit(app.getString(R.string.rename_invalid))
                Rename.Outcome.EXISTS -> _messages.tryEmit(app.getString(R.string.rename_exists, name.trim()))
                Rename.Outcome.FAILED -> _messages.tryEmit(app.getString(R.string.rename_failed, result.name))
            }
        }
    }

    /** Show the text of a result as the index has it. */
    fun showText(result: SearchResult) {
        val engine = engine ?: return
        _state.update { it.copy(previewOf = result, preview = null, selected = emptyMap()) }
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

        /** Searches with fewer results than this are looked at for another spelling. */
        const val SUGGEST_BELOW = 200

        /** A search that stood this long with results is one to remember. */
        const val STANDS_AFTER_MILLIS = 2500L
    }
}
