package com.friday.assistant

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
import androidx.core.content.ContextCompat

object Reminders {
    private fun pending(context: Context, id: String) = PendingIntent.getBroadcast(context, 0,
        Intent(context, ReminderReceiver::class.java).setData(android.net.Uri.parse("friday://reminder/$id")).putExtra("id", id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun schedule(context: Context, id: String, due: Long) {
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pending(context, id))
    }
    fun cancel(context: Context, id: String) = (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(context, id))
}

/** Optional repeating routine nudges. AlarmManager delivers even when the app UI is closed. */
object RoutineReminders {
    private const val PREFS = "friday_life_routine"
    private const val KEY = "reminders_enabled"
    fun enabled(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, enabled).apply()
        if (enabled) schedule(context) else cancel(context)
    }
    private fun intent(context: Context, index: Int): PendingIntent =
        PendingIntent.getBroadcast(context, 2000 + index,
            Intent(context, RoutineReminderReceiver::class.java).putExtra("index", index),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun schedule(context: Context) {
        if (!enabled(context)) return
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        com.friday.assistant.routine.SevenDayRoutine.schedule.forEachIndexed { index, step ->
            val parts = step.time.split(":")
            val at = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, parts[0].toInt())
                set(java.util.Calendar.MINUTE, parts[1].toInt())
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) add(java.util.Calendar.DAY_OF_YEAR, 1)
            }
            alarms.setInexactRepeating(AlarmManager.RTC_WAKEUP, at.timeInMillis,
                AlarmManager.INTERVAL_DAY, intent(context, index))
        }
    }
    fun cancel(context: Context) {
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        com.friday.assistant.routine.SevenDayRoutine.schedule.indices.forEach {
            alarms.cancel(intent(context, it))
        }
    }
}
class RoutineReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!RoutineReminders.enabled(context)) return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val index = intent.getIntExtra("index", -1)
        val step = com.friday.assistant.routine.SevenDayRoutine.schedule.getOrNull(index) ?: return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("routine", "Friday daily routine", NotificationManager.IMPORTANCE_DEFAULT))
        val destination = Intent(context, MainActivity::class.java)
        if (index == 0 || step.time == "19:30") destination.action = "com.friday.assistant.PLAN"
        val open = PendingIntent.getActivity(context, 2000 + index, destination,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify(9000 + index, NotificationCompat.Builder(context, "routine")
            .setSmallIcon(R.drawable.ic_friday)
            .setContentTitle("Friday • " + step.time)
            .setContentText(when {
                index == 0 -> "Open your morning plan • " + step.title
                step.time == "19:30" -> "Review your week and plan tomorrow"
                else -> step.title
            })
            .setContentIntent(open)
            .setAutoCancel(true)
            .build())
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = Store(context)
        val entry = try { store.find(intent.getStringExtra("id").orEmpty())?.takeIf { it.kind == "task" && !it.done } } finally { store.close() } ?: return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("reminders", "Friday reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(entry.id.hashCode(), NotificationCompat.Builder(context, "reminders").setSmallIcon(R.drawable.ic_friday)
            .setContentTitle("A little nudge from Friday").setContentText(entry.text).setStyle(NotificationCompat.BigTextStyle().bigText(entry.text))
            .setContentIntent(open).setAutoCancel(true).build())
    }
}
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val store = Store(context)
        try { store.pendingTasks().forEach { Reminders.schedule(context, it.id, it.due) } } finally { store.close() }
        RoutineReminders.schedule(context)
    }
}
