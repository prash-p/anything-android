package io.github.prashp.anything

import android.content.res.Resources
import io.github.prashp.anything.engine.BackReport
import io.github.prashp.anything.engine.BinReport
import io.github.prashp.anything.engine.MovePlan
import io.github.prashp.anything.engine.MoveReport

/** What there is to say when files were moved, deleted or put back. */
class Reports(private val resources: Resources) {
    fun moved(report: MoveReport): String {
        val folder = Storage.displayPath(report.folder)
        val only = report.only
        val said = when {
            report.moved == 0 -> resources.getString(R.string.moved_nothing)
            only != null && name(only[0]) != name(only[1]) ->
                resources.getString(R.string.moved_one_as, name(only[0]), folder, name(only[1]))
            only != null -> resources.getString(R.string.moved_one, name(only[0]), folder)
            else -> resources.getQuantityString(R.plurals.moved, report.moved, report.moved, folder)
        }
        return sentence(
            said,
            listOf(
                R.string.note_failed to report.failed,
                R.string.note_skipped to report.skipped,
                R.string.note_stopped to report.left,
                R.string.note_here to report.here,
                R.string.note_gone to report.gone,
                R.string.note_into_itself to report.intoItself,
            ),
            report.reason,
        )
    }

    /** A move that there is nothing to do for. */
    fun nothingToMove(plan: MovePlan): String =
        moved(MoveReport(folder = plan.folder, here = plan.here, gone = plan.gone, intoItself = plan.intoItself))

    fun movedBack(report: BackReport): String {
        val said = when {
            report.back == 0 -> resources.getString(R.string.back_nothing)
            report.only != null -> resources.getString(
                R.string.back_one,
                name(report.only[1]),
                Storage.displayPath(report.only[1].substringBeforeLast('/')),
            )
            else -> resources.getQuantityString(R.plurals.back, report.back, report.back)
        }
        return sentence(
            said,
            listOf(
                R.string.note_failed to report.failed,
                R.string.note_taken to report.taken,
                R.string.note_stopped to report.stopped,
                R.string.note_gone to report.gone,
                R.string.note_put_away to report.putAway,
            ),
            report.reason,
        )
    }

    fun deleted(report: BinReport): String = bin(report, R.string.deleted_one, R.plurals.deleted)

    fun restored(report: BinReport): String = bin(report, R.string.restored_one, R.plurals.restored)

    private fun bin(report: BinReport, one: Int, many: Int): String {
        val done = report.done.size
        // What went wrong with the only one is all there is to say.
        if (done == 0 && report.failed == 1 && report.reason != null) return report.reason
        val said = when (done) {
            0 -> null
            1 -> resources.getString(one, name(report.done[0].first { "/.AnythingBin/" !in it }))
            else -> resources.getQuantityString(many, done, done)
        }
        val failed = report.failed.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.bin_failed, it, it) }
        return listOfNotNull(said, failed, report.reason).joinToString(". ")
    }

    /** What was done, what became of the others in a few words each, and why the first that failed did. */
    private fun sentence(said: String, others: List<Pair<Int, Int>>, reason: String?): String {
        val notes = others.filter { it.second > 0 }.joinToString(", ") { (note, count) -> resources.getString(note, count) }
        return listOfNotNull(if (notes.isEmpty()) said else "$said ($notes)", reason).joinToString(". ")
    }

    private fun name(path: String) = path.trimEnd('/').substringAfterLast('/')
}
