package io.github.prashp.anything

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.annotation.RequiresApi
import java.io.File

/** The files of the device: whether they may be read, and where they are. */
object Storage {
    /** On Android 11 and later access to all files is given in the settings, not in a dialog. */
    val askedInSettings: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun hasAccess(context: Context): Boolean =
        if (askedInSettings) {
            Environment.isExternalStorageManager()
        } else {
            context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    /** The page of the settings where access to all files is given to this app. */
    @RequiresApi(Build.VERSION_CODES.R)
    fun accessSettings(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.fromParts("package", context.packageName, null),
        )

    /** The same page for all apps, where a device does not have the one above. */
    @RequiresApi(Build.VERSION_CODES.R)
    fun accessSettingsOfAllApps(): Intent =
        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)

    /**
     * Where the user's files are: the storage of the device, and every
     * memory card or drive that is in it.
     */
    fun volumes(context: Context): List<File> {
        val found = LinkedHashSet<File>()
        @Suppress("DEPRECATION")
        found += Environment.getExternalStorageDirectory()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val manager = context.getSystemService(StorageManager::class.java)
            manager?.storageVolumes
                ?.filter { it.state == Environment.MEDIA_MOUNTED }
                ?.mapNotNullTo(found) { it.directory }
        } else {
            // Before Android 11 a volume does not say where it is. The
            // folder it has for this app does: <volume>/Android/data/<app>/files.
            context.getExternalFilesDirs(null).filterNotNull().mapNotNullTo(found) { dir ->
                dir.path.substringBefore("/Android/data/", "").takeIf { it.isNotEmpty() }?.let(::File)
            }
        }
        return found.filter { it.isDirectory }
    }

    /** A path as a person would say it: "Internal storage/Download" for /storage/emulated/0/Download. */
    fun displayPath(path: String): String {
        @Suppress("DEPRECATION")
        val primary = Environment.getExternalStorageDirectory()?.path
        for (root in listOfNotNull(primary, "/storage/emulated/0")) {
            if (path == root) return INTERNAL
            if (path.startsWith("$root/")) return INTERNAL + path.substring(root.length)
        }
        // A memory card: /storage/<its id>/…
        return path.removePrefix("/storage/")
    }

    private const val INTERNAL = "Internal storage"
}
