package io.github.prashp.anything

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import io.github.prashp.anything.engine.SearchResult
import java.io.File

/** What can be done with a result: open it, share it, show where it is. */
object Opener {
    /**
     * Open a file with the app that the user has for it; a folder in the Files app.
     *
     * The app may write the file as well as read it. An editor that is
     * given a file it can only read saves its changes as a copy somewhere
     * else, and the file that was found stays as it was.
     */
    fun open(context: Context, result: SearchResult): Boolean {
        if (result.isDir) return showFolder(context, result.path)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uriOf(context, result.path), mimeType(result.name))
            .addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_ACTIVITY_NEW_TASK,
            )
        return start(context, view, R.string.no_app_opens_this)
    }

    /** Whoever a file is shared with gets it to read: it is a copy they want, not the file. */
    fun share(context: Context, result: SearchResult): Boolean {
        val send = Intent(Intent.ACTION_SEND)
            .setType(mimeType(result.name))
            .putExtra(Intent.EXTRA_STREAM, uriOf(context, result.path))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return start(context, chooser, R.string.no_app_opens_this)
    }

    /** Share several files at once. Folders cannot be shared, and are left out. */
    fun share(context: Context, results: List<SearchResult>): Boolean {
        val files = results.filter { !it.isDir }
        if (files.size <= 1) return files.firstOrNull()?.let { share(context, it) } ?: false
        val types = files.map { mimeType(it.name) }.distinct()
        val send = Intent(Intent.ACTION_SEND_MULTIPLE)
            // One kind of file is said as it is; several as what they have in common.
            .setType(types.singleOrNull() ?: types.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files.map { uriOf(context, it.path) }))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return start(context, chooser, R.string.no_app_opens_this)
    }

    /** Show a folder in the Files app of the system. */
    fun showFolder(context: Context, folder: String): Boolean {
        val document = documentOf(folder) ?: return toast(context, R.string.cannot_show_folder)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(document, DocumentsContract.Document.MIME_TYPE_DIR)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return start(context, view, R.string.cannot_show_folder)
    }

    /** Put the full paths of these on the clipboard, one to a line. */
    fun copyPaths(context: Context, results: List<SearchResult>) {
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
        val label = results.singleOrNull()?.name ?: context.getString(R.string.app_name)
        clipboard.setPrimaryClip(ClipData.newPlainText(label, results.joinToString("\n") { it.path }))
    }

    private fun start(context: Context, intent: Intent, failure: Int): Boolean =
        try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            toast(context, failure)
        } catch (_: SecurityException) {
            toast(context, failure)
        }

    private fun toast(context: Context, message: Int): Boolean {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        return false
    }

    private fun uriOf(context: Context, path: String): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.files", File(path))

    fun mimeType(name: String): String {
        val extension = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "*/*"
    }

    /**
     * A folder as the Files app names it: the volume, a colon, and the
     * path on the volume. The storage of the device is "primary"; a card
     * is called by its id, which is its folder under /storage.
     */
    private fun documentOf(folder: String): Uri? {
        @Suppress("DEPRECATION")
        val primary = Environment.getExternalStorageDirectory()?.path
        val id = when {
            primary != null && (folder == primary || folder.startsWith("$primary/")) ->
                "primary:" + folder.removePrefix(primary).removePrefix("/")
            folder.startsWith("/storage/") -> {
                val rest = folder.removePrefix("/storage/")
                rest.substringBefore('/') + ":" + rest.substringAfter('/', "")
            }
            else -> return null
        }
        return DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", id)
    }
}
