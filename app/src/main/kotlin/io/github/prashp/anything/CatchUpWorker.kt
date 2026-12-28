package io.github.prashp.anything

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Brings the index up to date from time to time while the app is closed,
 * so that what was downloaded this morning is found this afternoon without
 * waiting. Android decides when it runs; never on a low battery.
 */
class CatchUpWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
    override fun doWork(): Result {
        if (!Storage.hasAccess(applicationContext)) return Result.success()
        return try {
            val app = applicationContext as AnythingApp
            // An engine that is opened here goes through the folders by
            // itself; one that was open all along is asked to.
            val wasOpen = app.isOpen
            val engine = app.engine()
            if (wasOpen) {
                engine.rescan()
                app.emptyOldFromBin()
            }
            // Android gives such work ten minutes. What is not read by
            // then is read the next time, or when the app is opened.
            engine.waitIdle(MAX_MILLIS)
            Result.success()
        } catch (_: Exception) {
            Result.success()
        }
    }

    companion object {
        private const val NAME = "catch-up"
        private const val MAX_MILLIS = 8 * 60 * 1000L

        /** See to it that the work is scheduled. Asking again changes nothing. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<CatchUpWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
