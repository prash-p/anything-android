package io.github.prashp.anything

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.prashp.anything.engine.BinItem
import io.github.prashp.anything.engine.Correction
import io.github.prashp.anything.engine.Engine
import io.github.prashp.anything.engine.EngineStatus
import io.github.prashp.anything.engine.Filter
import io.github.prashp.anything.engine.IndexSettings
import io.github.prashp.anything.engine.MovePlan
import io.github.prashp.anything.engine.MoveProgress
import io.github.prashp.anything.engine.Preview
import io.github.prashp.anything.engine.SearchMode
import io.github.prashp.anything.engine.SearchRequest
import io.github.prashp.anything.engine.SearchResult
import io.github.prashp.anything.engine.SortKey
import io.github.prashp.anything.engine.Suggestion
import io.github.prashp.anything.engine.TakenAnswer
import io.github.prashp.anything.ui.PageImage
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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

/** Something that was done with files and can be taken back, for a while. */
data class Undo(
    /** What was done, for the user. */
    val said: String,
    /** What was deleted: which things in the bin. Empty: it was a move. */
    val binned: List<String> = emptyList(),
)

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
    /** The search box is to be typed into: put the cursor there. */
    val typeOn: Boolean = false,
    /** The filters to choose from, and the name of the one that is chosen. Empty: none. */
    val filters: List<Filter> = emptyList(),
    val filter: String = "",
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
    /** The result that is looked at: as pages or as text, and the text once it is there. */
    val previewOf: SearchResult? = null,
    val asPages: Boolean = false,
    val preview: Preview? = null,
    /** A move that names in the folder are in the way of: what is to be done about them? */
    val asksAbout: MovePlan? = null,
    /** How far the move that is under way has come. */
    val moving: MoveProgress? = null,
    /** What was done last and can be taken back. */
    val undo: Undo? = null,
    /** What is in the bin. Null until it has been looked at. */
    val bin: List<BinItem>? = null,
) {
    /** The search on the screen as one to come back to. */
    val kept: KeptSearch
        get() = KeptSearch(query.trim(), mode, matchCase, wholeWord, regex, filter)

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
    private val reports = Reports(app.resources)

    /** Takes the offer to undo something back after a while. */
    private var offering: Job? = null

    /** The pages of a document are drawn one after the other: only the one that is waited for still. */
    private val drawing = Mutex()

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
                val filters = withContext(Dispatchers.IO) { runCatching { it.filters() }.getOrDefault(emptyList()) }
                _state.update { state -> state.copy(filters = filters) }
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
        // Its filter may have been removed since: then without, and that is said.
        val filter = _state.value.filters.find { it.name == search.filter }?.name.orEmpty()
        if (filter != search.filter) _messages.tryEmit(app.getString(R.string.filter_gone, search.filter))
        _state.update {
            it.copy(
                query = search.text,
                queryVersion = it.queryVersion + 1,
                mode = search.mode,
                matchCase = search.matchCase,
                wholeWord = search.wholeWord,
                regex = search.regex,
                filter = filter,
            )
        }
        search()
    }

    fun setFilter(name: String) = change { it.copy(filter = name) }
    fun setOrder(order: Order) = change { it.copy(order = order) }
    fun setMode(mode: SearchMode) = change { it.copy(mode = mode) }
    fun setMatchCase(on: Boolean) = change { it.copy(matchCase = on) }
    fun setWholeWord(on: Boolean) = change { it.copy(wholeWord = on) }
    fun setRegex(on: Boolean) = change { it.copy(regex = on) }

    /**
     * Look only in this folder, or in the one a file is in: that is put
     * into the search box, ready for more to be typed after it.
     */
    fun searchInFolder(result: SearchResult) {
        val folder = if (result.isDir) result.path else result.dir
        val search = runCatching { Engine.searchIn(folder) }.getOrNull()
        if (search == null) {
            _messages.tryEmit(app.getString(R.string.cannot_search_in, Storage.displayPath(folder)))
            return
        }
        // Where to look is said in the search language, which a regular expression is not.
        change {
            it.copy(query = search, queryVersion = it.queryVersion + 1, regex = false, typeOn = true, selected = emptyMap())
        }
    }

    /** The cursor is in the search box. */
    fun typing() = _state.update { it.copy(typeOn = false) }

    // ---- Filters ----------------------------------------------------------

    /** Keep this list of filters. [renamed]: one of them was called something else before, and is this now. */
    fun setFilters(filters: List<Filter>, renamed: Pair<String, String>? = null) {
        val engine = engine ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { engine.setFilters(filters) } }
                .onSuccess { kept ->
                    renamed?.let { (from, to) -> searches.renameFilter(from, to) }
                    val before = request(_state.value)
                    _state.update { state ->
                        val chosen = if (state.filter == renamed?.first) renamed.second else state.filter
                        state.copy(
                            filters = kept,
                            filter = kept.find { it.name == chosen }?.name.orEmpty(),
                            saved = searches.saved,
                            recent = searches.recent,
                        )
                    }
                    if (request(_state.value) != before) search()
                }
                .onFailure { _messages.tryEmit(it.message ?: it.toString()) }
        }
    }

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
            filter = state.filters.find { it.name == state.filter }?.search.orEmpty(),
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

    // ---- Moving and deleting ----------------------------------------------

    /** Put the selected files and folders into the bin. */
    fun deleteSelected() {
        val engine = engine ?: return
        val paths = _state.value.selected.values.map { it.path }
        clearSelection()
        if (paths.isEmpty()) return
        app.scope.launch {
            val report = withContext(Dispatchers.IO) {
                runCatching { engine.delete(paths, Storage.volumePaths(app)) }
            }
            report.onSuccess { said(reports.deleted(it), it.done.map { (_, id) -> id }) }
                .onFailure { _messages.tryEmit(it.message ?: it.toString()) }
        }
    }

    /**
     * Move files and folders into [folder]. Where names are taken there,
     * nothing is done until the user has said what about them
     * ([answerMove]).
     */
    fun move(results: List<SearchResult>, folder: String) {
        val engine = engine ?: return
        clearSelection()
        app.scope.launch {
            withContext(Dispatchers.IO) { runCatching { engine.planMove(results.map { it.path }, folder) } }
                .onSuccess { plan ->
                    when {
                        plan.count == 0 -> _messages.tryEmit(reports.nothingToMove(plan))
                        plan.taken.isNotEmpty() -> _state.update { it.copy(asksAbout = plan) }
                        else -> carryOut(engine, TakenAnswer.SKIP)
                    }
                }
                .onFailure { _messages.tryEmit(it.message ?: it.toString()) }
        }
    }

    /** What to do about names that are taken. Null: move nothing at all. */
    fun answerMove(answer: TakenAnswer?) {
        val engine = engine ?: return
        if (_state.value.asksAbout == null) return
        _state.update { it.copy(asksAbout = null) }
        if (answer != null) app.scope.launch { carryOut(engine, answer) }
    }

    private suspend fun carryOut(engine: Engine, answer: TakenAnswer) {
        watched(engine) { engine.carryOut(answer, Storage.volumePaths(app)) }
            .onSuccess { report ->
                val text = reports.moved(report)
                if (report.moved > 0) offerUndo(Undo(text)) else _messages.tryEmit(text)
            }
            .onFailure { _messages.tryEmit(it.message ?: it.toString()) }
    }

    /** Do something that moves files, and show how far it has come meanwhile. */
    private suspend fun <T> watched(engine: Engine, work: () -> T): Result<T> = coroutineScope {
        _state.update { it.copy(undo = null) }
        val watching = launch {
            var asked = false
            while (true) {
                delay(300)
                val progress = withContext(Dispatchers.IO) { runCatching { engine.moveProgress() }.getOrNull() }
                _state.update { it.copy(moving = progress) }
                // To another volume everything is copied, which may take
                // longer than the app stays on the screen.
                if (progress?.copying == true && !asked) {
                    asked = true
                    IndexingService.start(app)
                }
            }
        }
        val done = withContext(Dispatchers.IO) { runCatching(work) }
        watching.cancelAndJoin()
        _state.update { it.copy(moving = null) }
        done
    }

    fun stopMoving() {
        val engine = engine ?: return
        viewModelScope.launch(Dispatchers.IO) { quietly { engine.stopMoving() } }
    }

    /** Say what was done, with the offer to take it back if there is something to take back. */
    private fun said(text: String, binned: List<String>) {
        if (binned.isEmpty()) _messages.tryEmit(text) else offerUndo(Undo(text, binned))
    }

    private fun offerUndo(undo: Undo) {
        _state.update { it.copy(undo = undo) }
        offering?.cancel()
        offering = viewModelScope.launch {
            delay(UNDO_MILLIS)
            _state.update { if (it.undo == undo) it.copy(undo = null) else it }
        }
    }

    fun dismissUndo() = _state.update { it.copy(undo = null) }

    /** Take back what was done last. */
    fun undo() {
        val engine = engine ?: return
        val undo = _state.value.undo ?: return
        dismissUndo()
        app.scope.launch {
            if (undo.binned.isNotEmpty()) {
                restore(undo.binned)
            } else {
                watched(engine) { engine.takeBack(Storage.volumePaths(app)) }
                    .onSuccess { report ->
                        report ?: return@onSuccess
                        val text = reports.movedBack(report)
                        // What was not begun, or could not go back for now, can be taken back yet.
                        if (report.more) offerUndo(Undo(text)) else _messages.tryEmit(text)
                    }
                    .onFailure { _messages.tryEmit(it.message ?: it.toString()) }
            }
        }
    }

    // ---- The bin ------------------------------------------------------------

    /** See what is in the bin. */
    fun lookIntoBin() {
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                runCatching { Engine.bin(Storage.volumePaths(app)) }.getOrDefault(emptyList())
            }
            _state.update { it.copy(bin = items) }
        }
    }

    fun restoreFromBin(items: List<BinItem>) {
        app.scope.launch {
            restore(items.map { it.id })
            lookIntoBin()
        }
    }

    private suspend fun restore(ids: List<String>) {
        val engine = engine ?: return
        withContext(Dispatchers.IO) { runCatching { engine.restore(ids, Storage.volumePaths(app)) } }
            .onSuccess {
                _messages.tryEmit(reports.restored(it))
                // What is back is no longer there to be put back.
                _state.update { state -> if (state.undo?.binned?.any(ids::contains) == true) state.copy(undo = null) else state }
            }
            .onFailure { _messages.tryEmit(it.message ?: it.toString()) }
    }

    /** Delete these for good. */
    fun deleteForGood(items: List<BinItem>) {
        app.scope.launch {
            val failed = withContext(Dispatchers.IO) {
                runCatching { Engine.deleteForGood(items.map { it.id }, Storage.volumePaths(app)) }.getOrDefault(items.size)
            }
            if (failed > 0) _messages.tryEmit(app.resources.getQuantityString(R.plurals.not_deleted, failed, failed))
            _state.update { state ->
                if (state.undo?.binned?.any { id -> items.any { it.id == id } } == true) state.copy(undo = null) else state
            }
            lookIntoBin()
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

    /** Look at a result: as it looks where that can be drawn, else at its text. */
    fun look(result: SearchResult) {
        _state.update { it.copy(previewOf = result, preview = null, asPages = result.paged, selected = emptyMap()) }
        if (!result.paged) readText(result)
    }

    /** Show the pages of what is looked at, or its text. */
    fun lookAsPages(pages: Boolean) {
        val result = _state.value.previewOf ?: return
        _state.update { it.copy(asPages = pages) }
        if (!pages && _state.value.preview == null) readText(result)
    }

    private fun readText(result: SearchResult) {
        val engine = engine ?: return
        viewModelScope.launch {
            val preview = withContext(Dispatchers.IO) { runCatching { engine.preview(result.id) }.getOrNull() }
            _state.update {
                if (it.previewOf?.id == result.id) it.copy(preview = preview ?: Preview(text = "")) else it
            }
        }
    }

    /**
     * Page [page] of a result, no larger than this. Whoever no longer
     * waits for a page when its turn comes does not have it drawn.
     */
    suspend fun drawPage(result: SearchResult, page: Int, width: Int, height: Int): Result<PageImage> {
        val engine = engine ?: return Result.failure(IllegalStateException())
        return drawing.withLock {
            withContext(Dispatchers.IO) { runCatching { PageImage.of(engine.page(result.id, page, width, height)) } }
        }
    }

    fun closePreview() {
        _state.update { it.copy(previewOf = null, preview = null) }
    }

    private companion object {
        /** A search that is asked again keeps at most this many results on the screen. */
        const val MAX_KEPT = 500

        /** Searches with fewer results than this are looked at for another spelling. */
        const val SUGGEST_BELOW = 200

        /** A search that stood this long with results is one to remember. */
        const val STANDS_AFTER_MILLIS = 2500L

        /** For so long what was done last can be taken back, as in the desktop program. */
        const val UNDO_MILLIS = 2 * 60 * 1000L
    }
}
