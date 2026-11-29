package app.kimono.android

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import app.kimono.prayer.PrayerAlert
import app.kimono.prayer.PrayerAlerts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.time.Instant

/*
 * 礼 Times' notifications on Android: one waking alarm at a time, for the
 * soonest. When it goes off it tells that one and sets the next from the kept
 * timetable, so the chain carries on with the app closed; a restart, a new
 * timetable or a change of setting sets it again from now.
 */
object PrayerAlarms {
    private const val LOUD = "times"
    private const val QUIET = "times-quiet"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun platform(context: Context) = (context.applicationContext as KimonoApplication).platform

    /** The soonest alert gets the alarm; none cancels it. */
    fun schedule(context: Context, alerts: List<PrayerAlert>) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val next = alerts.firstOrNull()
        context.getSharedPreferences("prayer-widgets", Context.MODE_PRIVATE).edit().putBoolean("alerts", next != null).apply()
        val intent = Intent(context, PrayerAlarm::class.java).setAction(PrayerAlarm.RING)
        if (next != null) intent.putExtra("id", next.id).putExtra("at", next.at).putExtra("title", next.title).putExtra("body", next.body).putExtra("silent", next.silent)
        val ring = PendingIntent.getBroadcast(context, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (next == null) { alarms.cancel(ring); return }
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.at, ring)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.at, ring)
        /* The timetable keeps being fetched while there are notifications, as it is for the widgets. */
        PrayerWidgets.ensure(context)
    }

    /** Whether any notification is set, for the twice-daily fetch. */
    fun on(context: Context): Boolean = context.getSharedPreferences("prayer-widgets", Context.MODE_PRIVATE).getBoolean("alerts", false)

    fun ring(context: Context, intent: Intent, done: () -> Unit) {
        val app = context.applicationContext
        val at = intent.getLongExtra("at", 0)
        val title = intent.getStringExtra("title")
        /* Late by more than a quarter hour (the phone was off), it's no longer worth telling. */
        if (title != null && System.currentTimeMillis() - at < 15 * 60_000) tell(app, intent.getStringExtra("id") ?: title, title, intent.getStringExtra("body").orEmpty(), intent.getBooleanExtra("silent", false))
        scope.launch {
            try { PrayerAlerts.reschedule(platform(app), Instant.fromEpochMilliseconds(maxOf(at, System.currentTimeMillis() - 60_000))) } finally { done() }
        }
    }

    /** Again from now: the phone restarted, or its clock or zone changed. */
    fun restart(context: Context, done: () -> Unit = {}) {
        val app = context.applicationContext
        scope.launch { try { PrayerAlerts.reschedule(platform(app)) } finally { done() } }
    }

    private fun tell(context: Context, id: String, title: String, body: String, silent: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            if (manager.getNotificationChannel(LOUD) == null) manager.createNotificationChannel(NotificationChannel(LOUD, "Prayer times", NotificationManager.IMPORTANCE_HIGH))
            if (manager.getNotificationChannel(QUIET) == null) manager.createNotificationChannel(NotificationChannel(QUIET, "Prayer times, silent", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null); enableVibration(false) })
        }
        val open = Intent(context, MainActivity::class.java).setAction("app.kimono.prayer.OPEN").putExtra(AppUpdates.ROUTE, "prayer")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap = PendingIntent.getActivity(context, 2, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify(id.hashCode(), NotificationCompat.Builder(context, if (silent) QUIET else LOUD)
            .setSmallIcon(R.drawable.ic_crescent)
            .setContentTitle(title)
            .setContentText(body)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(if (silent) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setSilent(silent)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build())
    }
}

/** A prayer's notification is due; also the phone starting up, or its clock or zone changing. */
class PrayerAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        if (intent.action == RING) PrayerAlarms.ring(context, intent) { pending.finish() }
        else PrayerAlarms.restart(context) { pending.finish() }
    }

    companion object { const val RING = "app.kimono.prayer.RING" }
}
