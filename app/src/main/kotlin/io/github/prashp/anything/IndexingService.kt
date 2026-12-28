package io.github.prashp.anything

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.prashp.anything.engine.EngineStatus
import io.github.prashp.anything.engine.MoveProgress
import io.github.prashp.anything.ui.Format
import kotlin.concurrent.thread

/**
 * Keeps the app alive while it goes through the files for the first time,
 * or reads many of them, or moves files to another volume: Android stops
 * an app that is not on the screen, and a full phone takes longer to index
 * than anybody looks at it.
 *
 * The service does none of it itself. The engine works on its own
 * threads; this only shows a notification that says how far it is, which
 * is what lets the process stay, and ends when the engine is done.
 */
class IndexingService : Service() {
    @Volatile
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION,
                notification(EngineStatus(busy = true), null),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
            )
        } catch (_: Exception) {
            // Android did not let it start (the app was left in that very
            // moment): the index is brought up to date the next time.
            stopSelf()
            return START_NOT_STICKY
        }
        if (!running) {
            running = true
            thread(name = "indexing-notification", isDaemon = true) { follow() }
        }
        return START_NOT_STICKY
    }

    /** Say how far the engine is, once a second, until it has been idle for a while. */
    private fun follow() {
        val notifications = getSystemService(NotificationManager::class.java)
        var idle = 0
        while (running && idle < IDLE_POLLS) {
            val (status, moving) = try {
                val engine = (application as AnythingApp).engine()
                engine.status() to engine.moveProgress()
            } catch (_: Exception) {
                break
            }
            val busy = status.busy || moving != null
            idle = if (busy) 0 else idle + 1
            if (busy) quietly { notifications?.notify(NOTIFICATION, notification(status, moving)) }
            Thread.sleep(POLL_MILLIS)
        }
        running = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Android 15 lets such a service run six hours a day; then it has to end. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        running = false
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    private fun notification(status: EngineStatus, moving: MoveProgress?): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager?.getNotificationChannel(CHANNEL) == null) {
            manager?.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.indexing_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(if (moving != null) R.string.moving_title else R.string.indexing_title))
            .setContentText(moving?.let { movingText(this, it) } ?: progressText(this, status))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        val total = status.contentIndexed + status.contentFailed + status.contentPending
        if (moving != null) {
            builder.setProgress(moving.total, moving.at, moving.total <= 1)
        } else if (status.scanning == null && status.contentPending > 0 && total > 0) {
            // Pictures wait among the files that have been read: they are not counted here.
            builder.setProgress(total, total - status.contentPending, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    companion object {
        /** With fewer files than this left to read, the app is done before anybody leaves it. */
        const val WORTH_IT = 200

        private const val CHANNEL = "indexing"
        private const val NOTIFICATION = 1
        private const val POLL_MILLIS = 1000L
        private const val IDLE_POLLS = 3

        /** Start it. The app is on the screen when this is called, which is when Android allows it. */
        fun start(context: Context) {
            quietly { ContextCompat.startForegroundService(context, Intent(context, IndexingService::class.java)) }
        }

        /** How far a move is, in a line. */
        fun movingText(context: Context, moving: MoveProgress): String =
            if (moving.total > 1) {
                context.getString(R.string.moving_of, moving.at, moving.total, moving.name)
            } else {
                context.getString(R.string.moving_one, moving.name)
            }

        /** What the engine is doing, in a line. */
        fun progressText(context: Context, status: EngineStatus): String = when {
            status.catchingUp -> context.getString(R.string.status_checking)
            status.scanning != null ->
                context.getString(R.string.status_scanning, Format.count(status.scannedEntries))
            status.contentPending > 0 ->
                context.getString(R.string.status_reading, Format.count(status.contentPending))
            status.ocrWaiting > 0 ->
                context.getString(R.string.status_reading_pictures, Format.count(status.ocrWaiting))
            else -> context.getString(R.string.indexing_finishing)
        }
    }
}
