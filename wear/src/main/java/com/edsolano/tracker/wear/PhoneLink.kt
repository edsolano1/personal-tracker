package com.edsolano.tracker.wear

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.edsolano.tracker.widget.WatchAlert
import com.edsolano.tracker.widget.WatchNote
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageOptions
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import org.json.JSONObject

/** The last thing the phone said, kept on the watch so the number is there without the phone nearby. */
object Store {
    fun prefs(c: Context) = c.getSharedPreferences("wallet", Context.MODE_PRIVATE)!!

    fun read(c: Context): WatchNote? = WatchNote.read(prefs(c).getString("note", null))

    /** The question the phone last finished answering. */
    fun answered(c: Context): Long = prefs(c).getLong("answered", 0L)

    /** Keeps it and puts it on the watch face. False when it couldn't be read. */
    fun save(c: Context, json: String?, answered: Long = 0L): Boolean {
        if (WatchNote.read(json) == null) return false
        val same = json == prefs(c).getString("note", null)
        prefs(c).edit().putString("note", json).apply { if (answered > 0) putLong("answered", answered) }.apply()
        if (!same) ComplicationDataSourceUpdateRequester.create(c, ComponentName(c, WalletSpot::class.java)).requestUpdateAll()
        return true
    }

    fun map(item: DataItem): DataMap? = runCatching { DataMapItem.fromDataItem(item).dataMap }.getOrNull()

    fun save(c: Context, m: DataMap?) {
        save(c, m?.getString("json"), if (m == null || m.getBoolean("busy")) 0L else m.getLong("ask"))
    }

    /** What the phone sent before this app was here to hear it. [done] always runs. */
    fun pull(c: Context, done: () -> Unit) {
        runCatching {
            Wearable.getDataClient(c).dataItems.addOnCompleteListener { t ->
                runCatching {
                    t.result.use { items -> items.firstOrNull { it.uri.path == WatchNote.PATH }?.let { save(c, map(it)) } }
                }
                done()
            }
        }.onFailure { done() }
    }
}

/** Asks the phone for the newest numbers (his ask, 2026-12-26: "ping the phone for the numbers right when it's active"). */
object Ask {
    private const val FACE = 30 * 60 * 1000L

    /** [id] comes back with the answer. [sent] is false when the phone isn't connected. */
    fun phone(c: Context, id: Long, looking: Boolean, sent: (Boolean) -> Unit = {}) {
        Store.prefs(c).edit().putLong("askedAt", System.currentTimeMillis()).apply()
        runCatching {
            Wearable.getNodeClient(c).connectedNodes.addOnCompleteListener { t ->
                val near = runCatching { t.result }.getOrNull().orEmpty()
                val body = JSONObject().put("id", id).put("looking", looking).toString().toByteArray()
                near.forEach { Wearable.getMessageClient(c).sendMessage(it.id, WatchNote.ASK, body, MessageOptions(MessageOptions.MESSAGE_PRIORITY_HIGH)) }
                sent(near.isNotEmpty())
            }
        }.onFailure { sent(false) }
    }

    /** The watch face, about every half hour, for anything the phone couldn't have told it by itself. */
    fun fromFace(c: Context) {
        val now = System.currentTimeMillis()
        if (now - Store.prefs(c).getLong("askedAt", 0L) > FACE - 60_000) phone(c, now, looking = false)
    }
}

/** Spending alerts, on the wrist the moment the phone has them. */
object Alerts {
    private const val CHANNEL = "spend"
    private const val HOURS = 60 * 60 * 1000L

    private fun allowed(c: Context): Boolean {
        val m = NotificationManagerCompat.from(c)
        return m.areNotificationsEnabled() && m.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    /** True once, when Android still needs his OK. */
    fun shouldAsk(c: Context): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 33 || Store.prefs(c).getBoolean("offered", false)) return false
        if (ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return false
        Store.prefs(c).edit().putBoolean("offered", true).apply()
        return true
    }

    /** Tells the phone whether this watch shows its own alerts. When it can't, the phone's are copied over like any other app's. */
    fun tellPhone(c: Context) {
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Spending alerts", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) },
        )
        runCatching {
            val k = Wearable.getCapabilityClient(c)
            if (allowed(c)) k.addLocalCapability(WatchNote.SHOWS_ALERTS) else k.removeLocalCapability(WatchNote.SHOWS_ALERTS)
        }
    }

    @Synchronized
    fun show(c: Context, json: String?) {
        if (!allowed(c)) return
        val list = WatchAlert.read(json)
        val shown = Store.prefs(c).getStringSet("shown", emptySet()).orEmpty()
        WatchAlert.news(list, shown, System.currentTimeMillis()).forEach { runCatching { post(c, it) } }
        if (list.isNotEmpty()) Store.prefs(c).edit().putStringSet("shown", list.map { it.id }.toSet()).apply()
    }

    fun build(c: Context, a: WatchAlert): android.app.Notification {
        val open = PendingIntent.getActivity(
            c, 2, Intent(c, WalletScreen::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(if (a.kind == "hit") R.drawable.ic_hit else if (a.kind == "in") R.drawable.ic_in else R.drawable.ic_out)
            .setColor(if (a.kind == "in") PLUS else MINUS)
            .setContentTitle(a.title)
            .setContentText(a.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(a.text))
            .setWhen(a.at)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setLocalOnly(true)
            .setTimeoutAfter(12 * HOURS)
            .build()
    }

    @android.annotation.SuppressLint("MissingPermission") // allowed() just checked
    private fun post(c: Context, a: WatchAlert) = NotificationManagerCompat.from(c).notify(a.id, 1, build(c, a))
}

/** Android wakes this when the phone sends a new number or a new purchase. */
class PhoneLink : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        events.filter { it.type == DataEvent.TYPE_CHANGED }.forEach {
            when (it.dataItem.uri.path) {
                WatchNote.PATH -> Store.save(this, Store.map(it.dataItem))
                WatchAlert.PATH -> Alerts.show(this, Store.map(it.dataItem)?.getString("json"))
            }
        }
    }
}
