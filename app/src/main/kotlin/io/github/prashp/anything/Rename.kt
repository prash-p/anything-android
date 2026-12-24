package io.github.prashp.anything

import java.io.File

/** Giving a file or a folder another name, in the folder it is in. */
object Rename {
    enum class Outcome { DONE, UNCHANGED, INVALID, EXISTS, FAILED }

    /** What [file] is called afterwards, if [rename] says [Outcome.DONE]. */
    fun target(file: File, name: String): File = File(file.parentFile, name.trim())

    fun rename(file: File, name: String): Outcome {
        val name = name.trim()
        val to = target(file, name)
        return when {
            name == file.name -> Outcome.UNCHANGED
            name.isEmpty() || name == "." || name == ".." || '/' in name || '\u0000' in name -> Outcome.INVALID
            // The storage of a phone takes "Report" and "report" for one
            // name: there the file itself is what "exists" under the new one.
            to.exists() && !name.equals(file.name, ignoreCase = true) -> Outcome.EXISTS
            try {
                file.renameTo(to)
            } catch (_: SecurityException) {
                false
            } -> Outcome.DONE
            else -> Outcome.FAILED
        }
    }
}
