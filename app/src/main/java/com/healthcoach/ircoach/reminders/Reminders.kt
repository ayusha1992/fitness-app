package com.healthcoach.ircoach.reminders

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
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.healthcoach.ircoach.MainActivity
import com.healthcoach.ircoach.R
import com.healthcoach.ircoach.coach.CoachEngine
import com.healthcoach.ircoach.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

object Reminders {
    const val CHANNEL = "coach_reminders"
    private const val EXTRA_KIND = "kind"

    /** (kind, "HH:mm") for every daily reminder. kind is "weight" or a meal name. */
    private fun all(s: Settings): List<Pair<String, String>> =
        listOf("morning" to s.morningTime, "weight" to s.weightTime) + s.mealReminders() +
            listOf("evening" to s.eveningTime, "motivation" to "17:30", "mood" to s.moodTime) +
            (if (s.hydrationReminders) HYDRATION_TIMES.map { "hydration" to it } else emptyList())

    private val HYDRATION_TIMES = listOf("10:30", "12:30", "15:00", "17:00", "19:00")
    private const val ACTION_WATER = "com.healthcoach.ircoach.ADD_WATER"

    fun scheduleAll(ctx: Context) {
        val s = Settings(ctx)
        // Cancel stale hydration alarms when the user turns them off (request codes are positional).
        val items = all(s)
        items.forEachIndexed { i, (kind, time) -> schedule(ctx, i, kind, time) }
        for (i in items.size until items.size + HYDRATION_TIMES.size) cancel(ctx, i)
    }

    private fun cancel(ctx: Context, requestCode: Int) {
        val pi = PendingIntent.getBroadcast(
            ctx, requestCode, Intent(ctx, ReminderReceiver::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        ctx.getSystemService(AlarmManager::class.java).cancel(pi)
    }

    private fun schedule(ctx: Context, requestCode: Int, kind: String, hhmm: String) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            ctx, requestCode,
            Intent(ctx, ReminderReceiver::class.java).putExtra(EXTRA_KIND, kind),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val t = runCatching { LocalTime.parse(hhmm) }.getOrDefault(LocalTime.of(9, 0))
        var next = LocalDateTime.of(LocalDate.now(), t)
        if (!next.isAfter(LocalDateTime.now())) next = next.plusDays(1)
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    fun createChannel(ctx: Context) {
        val ch = NotificationChannel(CHANNEL, "Daily check-ins", NotificationManager.IMPORTANCE_HIGH)
        ch.description = "Weigh-in, meal, water, mood and motivation check-ins"
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    fun notify(ctx: Context, id: Int, text: String, waterAction: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val plain = text.replace("*", "")
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF2E7D4F.toInt())
            .setContentTitle("IR Coach")
            .setContentText(plain)
            .setStyle(NotificationCompat.BigTextStyle().bigText(plain))
            .setContentIntent(open)
            .setAutoCancel(true)
            .apply {
                if (waterAction) addAction(
                    0, "+250 ml",
                    PendingIntent.getBroadcast(
                        ctx, 77, Intent(ctx, WaterReceiver::class.java).setAction(ACTION_WATER),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
            }
            .build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }

    /** Pull today's device data; best effort (background reads need the app to be allowed to read in background). */
    private suspend fun syncDevice(ctx: Context, engine: CoachEngine) {
        val r = com.healthcoach.ircoach.health.HealthSync(ctx).syncToday()
        r.weightKg?.let { engine.onDeviceWeight(it) }
    }

    class ReminderReceiver : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val kind = intent.getStringExtra(EXTRA_KIND) ?: return
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val engine = CoachEngine(ctx.applicationContext)
                    if (Settings(ctx).deviceSync) runCatching { syncDevice(ctx, engine) }
                    val text = when (kind) {
                        "weight" -> engine.weightReminder()
                        "morning" -> engine.morningGreeting()
                        "evening" -> engine.eveningCheck()
                        "hydration" -> engine.hydrationNudge()
                        "mood" -> engine.moodCheckin()
                        "motivation" -> engine.motivationNudge()
                        else -> engine.mealReminder(kind)?.let { r -> engine.nextMealNudge()?.let { n -> "$r\n$n" } ?: r }
                    }
                    if (text != null) notify(ctx, kind.hashCode(), text, waterAction = kind == "hydration")
                    MainActivity.refresh.tryEmit(Unit)
                } finally {
                    scheduleAll(ctx) // queue tomorrow's alarm
                    pending.finish()
                }
            }
        }
    }

    /** Adds a glass of water from the notification button without opening the app. */
    class WaterReceiver : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action != ACTION_WATER) return
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    CoachEngine(ctx.applicationContext).addWaterSilently(250)
                    NotificationManagerCompat.from(ctx).cancel("hydration".hashCode())
                    MainActivity.refresh.tryEmit(Unit)
                } finally { pending.finish() }
            }
        }
    }

    class BootReceiver : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
                intent.action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED ||
                intent.action == Intent.ACTION_TIMEZONE_CHANGED
            ) scheduleAll(ctx)
        }
    }
}
