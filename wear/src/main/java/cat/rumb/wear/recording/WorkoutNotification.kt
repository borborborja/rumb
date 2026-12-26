package cat.rumb.wear.recording

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import cat.rumb.wear.MainActivity
import cat.rumb.wear.R
import cat.rumb.wear.data.Stage
import cat.rumb.wear.data.duration
import cat.rumb.wear.data.km

class WorkoutNotification(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val tap = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.recording), NotificationManager.IMPORTANCE_LOW),
        )
    }

    fun build(state: Readings? = null): Notification {
        val paused = state?.outing?.stage == Stage.PAUSED
        val title = context.getString(if (paused) R.string.paused else R.string.recording)
        val details = state?.outing?.let {
            km(it.distanceM) + " " + context.getString(R.string.unit_km) + " · " + duration(it.elapsedMs)
        } ?: context.getString(R.string.wait_for_gps)
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_recording)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setContentIntent(tap)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentTitle(title)
            .setContentText(details)
        if (state != null) {
            val command = if (paused) Command.RESUME else Command.PAUSE
            val action = Intent(context, WorkoutService::class.java).setAction(command.name)
            val button = PendingIntent.getService(context, command.ordinal, action, PendingIntent.FLAG_IMMUTABLE)
            builder.addAction(0, context.getString(if (paused) R.string.resume else R.string.pause), button)
        }
        OngoingActivity.Builder(context, ID, builder)
            .setStaticIcon(R.drawable.ic_recording)
            .setTouchIntent(tap)
            .setStatus(Status.Builder().addTemplate(if (paused) title else details).build())
            .build().apply(context)
        return builder.build()
    }

    fun update(state: Readings) {
        if (manager.areNotificationsEnabled()) manager.notify(ID, build(state))
    }

    companion object {
        const val ID = 14
        private const val CHANNEL = "workout"
    }
}
