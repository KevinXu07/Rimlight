package com.kevinxu.rimlight.data.align

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.kevinxu.rimlight.AppGraph
import com.kevinxu.rimlight.shared.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val CANCEL = "cancel"
private const val PROGRESS_CHANNEL = "align"
private const val RESULT_CHANNEL = "align-result"
private const val PROGRESS_ID = 1
private const val RESULT_ID = 2

/** Keeps the app running as long as there is something to align, and shows how far that is. The work itself is done elsewhere. */
class AlignService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val work by lazy { AppGraph.instance.align as AndroidAlignWork }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var isWatching = false
    private var latestStart = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStart = startId
        // The system insists on this after every start, even if there is nothing left to do.
        show(progress(work.state.value.busy))
        if (intent?.action == CANCEL) work.cancel()
        if (!isWatching) {
            isWatching = true
            scope.launch {
                work.state.map { it.busy }.distinctUntilChangedBy { it?.label to it?.percent }.takeWhile { it != null }
                    .collect { notifications.notify(PROGRESS_ID, progress(it)) }
                isWatching = false
                work.ending?.takeIf { !work.isWatched }?.let { notifications.notify(RESULT_ID, result(it)) }
                stopForeground(STOP_FOREGROUND_REMOVE)
                // Unless there is more to do already.
                stopSelf(latestStart)
            }
        }
        return START_NOT_STICKY
    }

    private fun show(notification: Notification) = when {
        Build.VERSION.SDK_INT >= 35 -> startForeground(PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
        Build.VERSION.SDK_INT >= 29 -> startForeground(PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else -> startForeground(PROGRESS_ID, notification)
    }

    /** The system only allows some hours a day for this. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        work.cancel()
        stopSelf()
    }

    override fun onDestroy() = scope.cancel()

    private val Busy.percent: Int? get() = progress?.let { (it * 100).roundToInt() }

    private fun progress(busy: Busy?): Notification {
        val percent = busy?.percent
        val cancel = PendingIntent.getService(this, 0, Intent(this, AlignService::class.java).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE)
        return builder(PROGRESS_CHANNEL)
            .setContentTitle("音画对齐")
            .setContentText(busy?.label)
            .setSubText(percent?.let { "$it%" })
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(app())
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_align), "取消", cancel).build())
            .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .build()
    }

    private fun result(ending: Ending): Notification = builder(RESULT_CHANNEL)
        .setContentTitle(ending.title)
        .setContentText(ending.text)
        .setAutoCancel(true)
        .setContentIntent(ending.video?.let(::video) ?: app())
        .build()

    private fun builder(channel: String) = Notification.Builder(this, channel).setSmallIcon(R.drawable.ic_align).also {
        notifications.createNotificationChannels(
            listOf(
                NotificationChannel(PROGRESS_CHANNEL, "对齐进度", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
                NotificationChannel(RESULT_CHANNEL, "对齐结果", NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    private fun app(): PendingIntent =
        PendingIntent.getActivity(this, 0, packageManager.getLaunchIntentForPackage(packageName)!!, PendingIntent.FLAG_IMMUTABLE)

    private fun video(uri: Uri): PendingIntent {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(this, 1, view, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        /** Someone has just asked for the work, so this is allowed. If it fails after all, the work is only less safe from the system. */
        fun start(context: Context) {
            runCatching { context.startForegroundService(Intent(context, AlignService::class.java)) }.onFailure { Log.w("Align", "service", it) }
        }
    }
}
