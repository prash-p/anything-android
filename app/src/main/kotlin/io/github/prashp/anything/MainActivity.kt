package io.github.prashp.anything

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.prashp.anything.engine.SearchResult
import io.github.prashp.anything.ui.AccessScreen
import io.github.prashp.anything.ui.AnythingTheme
import io.github.prashp.anything.ui.FailureScreen
import io.github.prashp.anything.ui.FolderActions
import io.github.prashp.anything.ui.FolderPicker
import io.github.prashp.anything.ui.FoldersScreen
import io.github.prashp.anything.ui.HelpScreen
import io.github.prashp.anything.ui.IndexSheet
import io.github.prashp.anything.ui.OptionsActions
import io.github.prashp.anything.ui.OptionsSheet
import io.github.prashp.anything.ui.RenameDialog
import io.github.prashp.anything.ui.SearchActions
import io.github.prashp.anything.ui.SearchScreen
import io.github.prashp.anything.ui.TextScreen

/** What is on the screen besides the search. */
private enum class Page { SEARCH, FOLDERS, HELP, PICK_FOLDER, PICK_LEFT_OUT }

class MainActivity : ComponentActivity() {
    private val model: SearchViewModel by viewModels()

    /** Android 8 to 10: the system asks in a dialog. */
    private val askInDialog =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { model.checkAccess() }

    /** Android 13 and later: whether the progress of a long indexing may be shown. Either answer is fine. */
    private val askForNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AnythingTheme { App() }
        }
    }

    @Composable
    private fun App() {
        val state by model.state.collectAsStateWithLifecycle()
        // Whenever the app is in front: coming back from the settings is
        // how it learns that it may read the files.
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                model.checkAccess()
                model.followStatus()
            }
        }
        LaunchedEffect(Unit) {
            model.messages.collect { Toast.makeText(this@MainActivity, it, Toast.LENGTH_SHORT).show() }
        }
        LaunchedEffect(state.ready) {
            if (state.ready) askForNotificationsOnce()
        }

        var page by rememberSaveable { mutableStateOf(Page.SEARCH) }
        var showsIndex by rememberSaveable { mutableStateOf(false) }
        var showsOptions by rememberSaveable { mutableStateOf(false) }
        var confirmsDelete by rememberSaveable { mutableStateOf(false) }
        var renamed by remember { mutableStateOf<SearchResult?>(null) }
        val previewOf = state.previewOf
        val selected = state.selected.values.toList()

        when {
            !state.access -> AccessScreen(inSettings = Storage.askedInSettings, onAllow = ::askForAccess)
            state.failure != null -> FailureScreen(state.failure!!)
            previewOf != null -> TextScreen(previewOf, state.preview, onBack = model::closeText)
            page == Page.FOLDERS -> FoldersScreen(
                state,
                FolderActions(
                    onBack = { page = Page.SEARCH },
                    onAdd = { page = Page.PICK_FOLDER },
                    onRemove = model::removeFolder,
                    onNamesOnly = model::setNamesOnly,
                    onLeaveOut = { page = Page.PICK_LEFT_OUT },
                    onTakeBackIn = model::takeBackIn,
                    onPatterns = model::setExcludePatterns,
                    onIndexHidden = model::setIndexHidden,
                    onReadsContents = model::setReadsContents,
                    onReadsPictures = model::setReadsPictures,
                ),
            )
            page == Page.PICK_FOLDER || page == Page.PICK_LEFT_OUT -> {
                val leavesOut = page == Page.PICK_LEFT_OUT
                FolderPicker(
                    title = stringResource(if (leavesOut) R.string.picker_leave_out else R.string.picker_index),
                    list = { Storage.folders(this, it, hidden = state.settings.indexHidden) },
                    onChoose = { folder ->
                        if (leavesOut) model.leaveOut(folder) else model.addFolder(folder)
                        page = Page.FOLDERS
                    },
                    onCancel = { page = Page.FOLDERS },
                )
            }
            page == Page.HELP -> HelpScreen(
                onBack = { page = Page.SEARCH },
                onExample = {
                    model.putQuery(it)
                    page = Page.SEARCH
                },
            )
            else -> {
                // Back ends a selection, then empties the search box, then leaves.
                BackHandler(enabled = selected.isNotEmpty() || state.query.isNotEmpty()) {
                    if (selected.isNotEmpty()) model.clearSelection() else model.putQuery("")
                }
                SearchScreen(
                    state,
                    SearchActions(
                        onQuery = model::setQuery,
                        onPutQuery = model::putQuery,
                        onKind = model::setKind,
                        onLoadMore = model::loadMore,
                        onOpen = ::open,
                        onToggleSaved = model::toggleSaved,
                        onComeBackTo = model::comeBackTo,
                        onUnsave = model::toggleSaved,
                        onForget = model::forget,
                        onForgetRecent = model::forgetRecent,
                        onToggleSelected = model::toggleSelected,
                        onClearSelection = model::clearSelection,
                        onSelectAll = model::selectAll,
                        onShareSelected = {
                            if (Opener.share(this, selected)) model.used(selected)
                            model.clearSelection()
                        },
                        onDeleteSelected = { confirmsDelete = true },
                        onCopyPaths = {
                            Opener.copyPaths(this, selected)
                            toast(resources.getQuantityString(R.plurals.paths_copied, selected.size, selected.size))
                            model.clearSelection()
                        },
                        onShowFolder = { result ->
                            if (Opener.showFolder(this, result.dir)) model.used(result)
                            model.clearSelection()
                        },
                        onShowText = model::showText,
                        onRename = { renamed = it },
                        onShowOptions = { showsOptions = true },
                        onShowFolders = { page = Page.FOLDERS },
                        onShowIndex = { showsIndex = true },
                        onShowHelp = { page = Page.HELP },
                        onRescan = model::rescan,
                    ),
                )
            }
        }

        if (showsOptions) {
            OptionsSheet(
                state = state,
                actions = OptionsActions(
                    onMode = model::setMode,
                    onMatchCase = model::setMatchCase,
                    onWholeWord = model::setWholeWord,
                    onRegex = model::setRegex,
                    onOrder = model::setOrder,
                ),
                onDismiss = { showsOptions = false },
            )
        }
        if (showsIndex) {
            IndexSheet(
                state = state,
                version = BuildConfig.VERSION_NAME,
                onDismiss = { showsIndex = false },
                onFolders = {
                    showsIndex = false
                    page = Page.FOLDERS
                },
                onRescan = model::rescan,
            )
        }
        renamed?.let { result ->
            RenameDialog(
                name = result.name,
                onRename = {
                    renamed = null
                    model.rename(result, it)
                },
                onDismiss = { renamed = null },
            )
        }
        if (confirmsDelete) {
            val files = selected.count { !it.isDir }
            AlertDialog(
                onDismissRequest = { confirmsDelete = false },
                title = { Text(pluralStringResource(R.plurals.delete_title, files, files)) },
                text = { Text(stringResource(R.string.delete_warning)) },
                confirmButton = {
                    TextButton(onClick = {
                        confirmsDelete = false
                        model.deleteSelected()
                    }) { Text(stringResource(R.string.action_delete)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmsDelete = false }) { Text(stringResource(R.string.picker_cancel)) }
                },
            )
        }
    }

    private fun open(result: SearchResult) {
        if (Opener.open(this, result)) model.used(result)
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun askForAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            askInDialog.launch(Storage.LEGACY_PERMISSION)
            return
        }
        try {
            startActivity(Storage.accessSettings(this))
        } catch (_: ActivityNotFoundException) {
            quietly { startActivity(Storage.accessSettingsOfAllApps()) }
        }
    }

    /**
     * The notification that says how far a long indexing is cannot be
     * shown on Android 13 and later unless the user allows it. Asked
     * once; indexing goes on the same without it.
     */
    private fun askForNotificationsOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val settings = getSharedPreferences("app", Context.MODE_PRIVATE)
        if (settings.getBoolean(ASKED_FOR_NOTIFICATIONS, false)) return
        settings.edit { putBoolean(ASKED_FOR_NOTIFICATIONS, true) }
        quietly { askForNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }

    private companion object {
        const val ASKED_FOR_NOTIFICATIONS = "asked_for_notifications"
    }
}
