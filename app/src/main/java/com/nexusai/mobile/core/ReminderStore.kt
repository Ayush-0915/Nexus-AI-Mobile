package com.nexusai.mobile.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local offline reminder storage (SharedPreferences + AlarmManager).
 * Survives app close and device reboot via BootReceiver.
 */
object ReminderStore {
    private const val PREF = "nexus_reminders_store"
    private const val KEY_LIST = "items"

    data class Item(val id: Int, val text: String, val atMs: Long)

    fun list(context: Context): List<Item> {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_LIST, "[]") ?: "[]"
        val out = mutableListOf<Item>()
        val now = System.currentTimeMillis()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val at = o.getLong("at")
                if (at > now - 60_000L) {
                    out.add(Item(o.getInt("id"), o.getString("text"), at))
                }
            }
        }
        return out.sortedBy { it.atMs }
    }

    private fun save(context: Context, items: List<Item>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().put("id", it.id).put("text", it.text).put("at", it.atMs))
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_LIST, arr.toString()).apply()
    }

    fun schedule(context: Context, text: String, triggerAtMs: Long): Item {
        val id = ((System.currentTimeMillis() xor text.hashCode().toLong()) and 0x7FFFFFFFL).toInt()
        val item = Item(id, text, triggerAtMs)
        val items = list(context).toMutableList().apply { add(item) }
        save(context, items)
        armAlarm(context, item)
        return item
    }

    fun armAlarm(context: Context, item: Item) {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(ReminderReceiver.EXTRA_TEXT, item.text)
            putExtra(ReminderReceiver.EXTRA_ID, item.id)
        }
        val pi = PendingIntent.getBroadcast(
            context, item.id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.atMs, pi)
    }

    fun remove(context: Context, id: Int) {
        val kept = list(context).filterNot { it.id == id }
        save(context, kept)
    }

    fun clearAll(context: Context): Int {
        val items = list(context)
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        items.forEach { item ->
            val pi = PendingIntent.getBroadcast(
                context, item.id, Intent(context, ReminderReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) am.cancel(pi)
        }
        save(context, emptyList())
        return items.size
    }

    fun formatList(context: Context): String {
        val items = list(context).filter { it.atMs > System.currentTimeMillis() }
        if (items.isEmpty()) return "You have no upcoming reminders."
        val fmt = SimpleDateFormat("d MMM, h:mm a", Locale.US)
        return items.joinToString("\n") { "• ${it.text} (${fmt.format(Date(it.atMs))})" }
    }
}
