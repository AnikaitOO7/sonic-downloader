package com.sonicdownloader.mobile

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import java.util.concurrent.TimeUnit

internal object SonicNotifications {
    private const val JOB = 47638
    private const val UPDATE = 47639
    private const val RELEASES = "sonic-releases"
    const val PROGRESS = "sonic-media-progress"
    const val VIEW = "com.sonicdownloader.mobile.VIEW_NOTIFICATION"
    val targets = listOf("progress", "queue", "manager", "torrent", "settings", "downloads", "update")

    fun prefs(context: Context) = context.getSharedPreferences("sonic_alerts", Context.MODE_PRIVATE)

    fun open(context: Context, target: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).setAction(VIEW).putExtra("screen", target)
        return PendingIntent.getActivity(context, targets.indexOf(target), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun initialize(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(listOf(
            NotificationChannel(PROGRESS, "Media and app download progress", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(RELEASES, "SONIC updates", NotificationManager.IMPORTANCE_DEFAULT)
        ))
        if (prefs(context).getString("lastRelease", "") == ReleaseFeed.installedVersion(context)) manager.cancel(UPDATE)
        schedule(context)
    }

    fun schedule(context: Context): Boolean {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (!prefs(context).getBoolean("updates", true)) {
            scheduler.cancel(JOB)
            context.getSystemService(NotificationManager::class.java).cancel(UPDATE)
            return true
        }
        if (scheduler.getPendingJob(JOB) != null) return true
        val job = JobInfo.Builder(JOB, ComponentName(context, ReleaseCheckService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(TimeUnit.HOURS.toMillis(6))
            .setPersisted(true)
            .build()
        return scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS
    }

    fun canCheck(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        return prefs(context).getBoolean("updates", true) && manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(RELEASES)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun announce(context: Context, release: Candidate) {
        val settings = prefs(context)
        if (!canCheck(context) || settings.getString("lastRelease", "") == release.version) return
        val notification = NotificationCompat.Builder(context, RELEASES)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("SONIC ${release.version} is available")
            .setContentText("Tap to review and download the update.")
            .setContentIntent(open(context, "update")).setAutoCancel(true).build()
        context.getSystemService(NotificationManager::class.java).notify(UPDATE, notification)
        settings.edit().putString("lastRelease", release.version).apply()
    }
}

class ReleaseCheckService : JobService() {
    private var worker: Thread? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (!SonicNotifications.canCheck(this)) return false
        val task = Thread({
            val result = runCatching { ReleaseFeed.fetchCandidate(applicationContext) }
            val current = Thread.currentThread()
            Handler(Looper.getMainLooper()).post {
                if (worker === current) {
                    worker = null
                    try {
                        result.getOrNull()?.let { SonicNotifications.announce(this, it) }
                    } finally {
                        jobFinished(params, false)
                    }
                }
            }
        }, "sonic-release-check")
        worker = task
        task.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        worker?.interrupt()
        worker = null
        return false
    }
}

internal class DownloadProgress(context: Context, private val target: String, private val title: String) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val settings = SonicNotifications.prefs(app)
    private val id = 47640 + SonicNotifications.targets.indexOf(target)
    private var lastTime = -1000L
    private var lastValue = -1
    private var lastStage = ""
    private var closed = false

    @Synchronized fun show(value: Int, stage: String) {
        val now = SystemClock.elapsedRealtime()
        if (closed || (value == lastValue && stage == lastStage)) return
        if (now - lastTime < 1000 && stage == lastStage) return
        lastTime = now
        lastValue = value
        lastStage = stage
        if (!settings.getBoolean("progress", true) || !manager.areNotificationsEnabled()) return
        runCatching {
            val text = if (value in 1..99) "$stage · $value%" else stage
            val note = NotificationCompat.Builder(app, SonicNotifications.PROGRESS)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title).setContentText(text)
                .setContentIntent(SonicNotifications.open(app, target))
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setProgress(100, value.coerceIn(0, 100), value <= 0 || value >= 100)
                .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
                .setTimeoutAfter(TimeUnit.HOURS.toMillis(2)).build()
            manager.notify(id, note)
        }
    }

    @Synchronized fun clear() {
        closed = true
        manager.cancel(id)
    }

    companion object {
        fun clearAll(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            SonicNotifications.targets.indices.forEach { manager.cancel(47640 + it) }
        }
    }
}
