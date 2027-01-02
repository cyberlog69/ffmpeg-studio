package com.praveen.ffmpegstudio

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.praveen.ffmpegstudio.core.JobKind
import com.praveen.ffmpegstudio.core.JobRecord
import com.praveen.ffmpegstudio.core.JobStatus
import com.praveen.ffmpegstudio.core.StudioState

/** Keeps an ongoing notification with a progress bar in sync with running jobs. */
class JobNotifier(context: Context) {
    private val appContext = context.applicationContext
    private val manager = NotificationManagerCompat.from(appContext)
    private var lastRunningIds: List<String> = emptyList()
    private var lastSignature: String = ""

    init {
        ensureChannel()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, "Job progress", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Progress for running conversions, combines and splits."
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    private fun canNotify(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun update(state: StudioState) {
        val running = state.jobs.filter { it.status == JobStatus.RUNNING }
        if (running.isNotEmpty()) {
            lastRunningIds = running.map { it.id }
            if (canNotify()) postProgress(running)
            return
        }
        if (lastRunningIds.isEmpty()) return
        lastRunningIds = emptyList()
        lastSignature = ""
        manager.cancel(ACTIVE_ID)
        val finished = state.jobs.firstOrNull { it.status != JobStatus.RUNNING }
        if (finished != null && canNotify()) postFinished(finished)
    }

    private fun postProgress(running: List<JobRecord>) {
        val single = running.singleOrNull()
        val title: String
        val text: String
        val subText: String
        val indeterminate: Boolean
        val percent: Int
        if (single != null) {
            title = when (single.kind) {
                JobKind.FFMPEG -> "Converting"
                JobKind.COMBINE -> "Combining"
                JobKind.SPLIT -> "Splitting"
            }
            text = single.progressText
            subText = single.title
            val progress = single.progress
            indeterminate = progress == null
            percent = ((progress ?: 0f).coerceIn(0f, 1f) * 100f).toInt()
        } else {
            title = "${running.size} jobs running"
            text = running.first().progressText
            subText = running.first().title
            val known = running.mapNotNull { it.progress }
            indeterminate = known.size < running.size
            percent = if (indeterminate) 0 else ((known.sum() / known.size).coerceIn(0f, 1f) * 100f).toInt()
        }
        val signature = "$title|$text|$subText|$indeterminate|$percent|${running.size}"
        if (signature == lastSignature) return
        lastSignature = signature

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(subText)
            .setContentIntent(contentIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setProgress(100, percent, indeterminate)
            .build()
        runCatching { manager.notify(ACTIVE_ID, notification) }
    }

    private fun postFinished(job: JobRecord) {
        val action = when (job.kind) {
            JobKind.FFMPEG -> "Convert"
            JobKind.COMBINE -> "Combine"
            JobKind.SPLIT -> "Split"
        }
        val outcome = when (job.status) {
            JobStatus.SUCCEEDED -> "finished"
            JobStatus.CANCELLED -> "cancelled"
            JobStatus.FAILED -> "failed"
            JobStatus.RUNNING -> "updated"
        }
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("$action $outcome")
            .setContentText(job.title)
            .setContentIntent(contentIntent())
            .setAutoCancel(true)
            .setSilent(true)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        runCatching { manager.notify(DONE_ID, notification) }
    }

    private fun contentIntent(): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            appContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val CHANNEL_ID = "job_progress"
        private const val ACTIVE_ID = 1001
        private const val DONE_ID = 1002
    }
}
