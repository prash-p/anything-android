package io.github.prashp.anything

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import io.github.prashp.anything.engine.Engine
import java.io.File
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * The app: it owns the one engine of the process, which lives as long as
 * the process does.
 */
class AnythingApp : Application() {
    private val lock = Any()
    private var opened: Engine? = null

    /**
     * For what is to be finished whatever becomes of the screen it was
     * asked for on: moving files.
     */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The engine is open in this process. */
    val isOpen: Boolean get() = synchronized(lock) { opened != null }

    /**
     * The engine, opened on first use. Opening reads the index from the
     * disk and takes a moment: not for the main thread. Nothing of the
     * storage can be read before the user has allowed it, so this is
     * called only after [Storage.hasAccess] says so.
     */
    fun engine(): Engine = synchronized(lock) {
        opened ?: Engine.open(File(noBackupFilesDir, "engine"), MlKitReader(), worker()).also { engine ->
            opened = engine
            indexStorageOnce(engine)
            emptyOldFromBin()
        }
    }

    /**
     * The program that documents are read in, a process of its own: a file
     * that breaks it does the app no harm. It is among the libraries of
     * the app because that is the one place Android lets a program of an
     * app be run from.
     */
    private fun worker() = File(applicationInfo.nativeLibraryDir, "libanything_worker.so")

    /** Delete for good what has been in the bin for a month. */
    fun emptyOldFromBin() {
        thread(name = "bin", isDaemon = true) {
            quietly { Engine.expireBin(Storage.volumePaths(this)) }
        }
    }

    /**
     * The first time, everything the user's storage holds is indexed: a
     * phone has no folders to choose from that a person would know.
     * Afterwards the list is the user's, an empty one included.
     */
    private fun indexStorageOnce(engine: Engine) {
        val settings = getSharedPreferences("engine", Context.MODE_PRIVATE)
        if (settings.getBoolean(FOLDERS_CHOSEN, false)) return
        for (volume in Storage.volumes(this)) {
            quietly { engine.addRoot(volume.path) }
            // What other apps keep for themselves: Android lets nobody
            // read it, so there is nothing to go through.
            for (private in listOf("Android/data", "Android/obb")) {
                val folder = File(volume, private)
                if (folder.isDirectory) quietly { engine.excludeFolder(folder.path) }
            }
        }
        settings.edit { putBoolean(FOLDERS_CHOSEN, true) }
    }

    private companion object {
        const val FOLDERS_CHOSEN = "folders_chosen"
    }
}
