package com.silacake.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONArray
import java.io.File

object Reminders {
    const val CHANNEL = "orders"
    private const val PREFS = "reminders"

    fun createChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL, ctx.getString(R.string.channel_name), NotificationManager.IMPORTANCE_HIGH)
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun pending(ctx: Context, id: Int, title: String = "", body: String = "", flags: Int): PendingIntent? {
        val i = Intent(ctx, ReminderReceiver::class.java)
            .putExtra("id", id).putExtra("title", title).putExtra("body", body)
        return PendingIntent.getBroadcast(ctx, id, i, flags or PendingIntent.FLAG_IMMUTABLE)
    }

    fun scheduleOne(ctx: Context, id: Int, at: Long, title: String, body: String) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = pending(ctx, id, title, body, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /** Replaces every scheduled reminder with the list sent by the app. */
    fun saveAndSchedule(ctx: Context, json: String) {
        File(ctx.filesDir, "reminders.json").writeText(json)
        apply(ctx, json)
    }

    fun apply(ctx: Context, json: String) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val am = ctx.getSystemService(AlarmManager::class.java)
        prefs.getStringSet("ids", emptySet())?.forEach { s ->
            s.toIntOrNull()?.let { id ->
                pending(ctx, id, flags = PendingIntent.FLAG_NO_CREATE)?.let { am.cancel(it); it.cancel() }
            }
        }
        val ids = mutableSetOf<String>()
        val now = System.currentTimeMillis()
        val arr = try { JSONArray(json) } catch (e: Exception) { JSONArray() }
        for (k in 0 until arr.length()) {
            val o = arr.optJSONObject(k) ?: continue
            val at = o.optLong("at")
            if (at <= now) continue
            val id = o.optInt("id")
            scheduleOne(ctx, id, at, o.optString("title"), o.optString("body"))
            ids.add(id.toString())
        }
        prefs.edit().putStringSet("ids", ids).apply()
    }

    fun restore(ctx: Context) {
        val f = File(ctx.filesDir, "reminders.json")
        if (f.exists()) apply(ctx, f.readText())
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Reminders.createChannel(ctx)
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val body = intent.getStringExtra("body") ?: ""
        val n = NotificationCompat.Builder(ctx, Reminders.CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_cake)
            .setColor(0xFF6D1A36.toInt())
            .setContentTitle(intent.getStringExtra("title") ?: "سيلا كيك")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(intent.getIntExtra("id", 1), n)
        } catch (_: SecurityException) {
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) Reminders.restore(ctx)
    }
}
