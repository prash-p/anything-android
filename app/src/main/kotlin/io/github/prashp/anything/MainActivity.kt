package io.github.prashp.anything

import android.Manifest
import android.content.ActivityNotFoundException
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.prashp.anything.engine.SearchResult
import io.github.prashp.anything.ui.AccessScreen
import io.github.prashp.anything.ui.AnythingTheme
import io.github.prashp.anything.ui.FailureScreen
import io.github.prashp.anything.ui.IndexSheet
import io.github.prashp.anything.ui.ResultSheet
import io.github.prashp.anything.ui.SearchActions
import io.github.prashp.anything.ui.SearchScreen
import io.github.prashp.anything.ui.TextScreen

class MainActivity : ComponentActivity() {
    private val model: SearchViewModel by viewModels()

    /** Android 8 to 10: the system asks in a dialog. */
    private val askInDialog =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { model.checkAccess() }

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

        var chosen by remember { mutableStateOf<SearchResult?>(null) }
        var showsIndex by remember { mutableStateOf(false) }
        val previewOf = state.previewOf

        when {
            !state.access -> AccessScreen(inSettings = Storage.askedInSettings, onAllow = ::askForAccess)
            state.failure != null -> FailureScreen(state.failure!!)
            previewOf != null -> TextScreen(previewOf, state.preview, onBack = model::closeText)
            else -> SearchScreen(
                state,
                SearchActions(
                    onQuery = model::setQuery,
                    onKind = model::setKind,
                    onOrder = model::setOrder,
                    onLoadMore = model::loadMore,
                    onOpen = ::open,
                    onChoose = { chosen = it },
                    onShowIndex = { showsIndex = true },
                    onRescan = model::rescan,
                ),
            )
        }

        chosen?.let { result ->
            val done = { chosen = null }
            ResultSheet(
                result = result,
                onDismiss = done,
                onOpen = {
                    done()
                    open(result)
                },
                onShare = {
                    done()
                    if (Opener.share(this, result)) model.used(result)
                },
                onShowFolder = {
                    done()
                    if (Opener.showFolder(this, result.dir)) model.used(result)
                },
                onShowText = {
                    done()
                    model.showText(result)
                },
                onCopyPath = {
                    done()
                    Opener.copyPath(this, result)
                    Toast.makeText(this, R.string.path_copied, Toast.LENGTH_SHORT).show()
                },
            )
        }
        if (showsIndex) {
            IndexSheet(
                state = state,
                version = BuildConfig.VERSION_NAME,
                onDismiss = { showsIndex = false },
                onReadsContents = model::setReadsContents,
                onRescan = model::rescan,
            )
        }
    }

    private fun open(result: SearchResult) {
        if (Opener.open(this, result)) model.used(result)
    }

    private fun askForAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            askInDialog.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
            return
        }
        try {
            startActivity(Storage.accessSettings(this))
        } catch (_: ActivityNotFoundException) {
            quietly { startActivity(Storage.accessSettingsOfAllApps()) }
        }
    }
}
