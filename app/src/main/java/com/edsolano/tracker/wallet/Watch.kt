package com.edsolano.tracker.wallet

import android.content.Context
import com.edsolano.tracker.widget.WatchAlert
import com.edsolano.tracker.widget.WatchNote
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Keeps the wallet number on his watch current (his ask, 2026-12-26). */
object Watch {
    private var sent = ""
    private fun prefs(c: Context) = c.getSharedPreferences("watch", Context.MODE_PRIVATE)

    /** Only when something on the watch would change. Android holds on to it until the watch is near. */
    @Synchronized
    fun send(c: Context) {
        runCatching {
            val json = BankAlerts.watch(c)?.json() ?: return
            if (json == sent) return
            put(c, json, 0, false).addOnSuccessListener { sent = json }
        }
    }

    private fun put(c: Context, json: String, ask: Long, busy: Boolean): Task<*> =
        Wearable.getDataClient(c).putDataItem(
            PutDataMapRequest.create(WatchNote.PATH).apply {
                dataMap.putString("json", json)
                dataMap.putLong("ask", ask)
                dataMap.putBoolean("busy", busy)
            }.asPutDataRequest().setUrgent(),
        )

    // ---- the watch asking ----

    @Volatile private var asked = 0L

    /** Answers the watch's last question. [busy] means the wallet is being read again and one more answer is coming. Not on the main thread. */
    fun answer(c: Context, busy: Boolean, ask: Long = asked) {
        asked = ask
        if (ask == 0L) return
        runCatching { BankAlerts.watch(c)?.json()?.let { Tasks.await(put(c, it, ask, busy), 5, TimeUnit.SECONDS) } }
    }

    /** He's looking, so read the wallet again unless it was just read. The watch face asks by itself now and then, which can wait longer. */
    fun due(looking: Boolean, age: Long): Boolean = age < 0 || age > (if (looking) 60_000L else 20 * 60_000L)

    // ---- spending alerts ----

    private val TOLD = setOf(Occasion.OUT, Occasion.HIT, Occasion.IN)

    /** True when the watch shows this one itself, so Android shouldn't copy the phone's over too and buzz twice. */
    fun shows(c: Context, what: Occasion): Boolean = what in TOLD && prefs(c).getBoolean("shows", false)

    @Synchronized
    fun alert(c: Context, title: String, text: String, what: Occasion) {
        if (!shows(c, what)) return
        runCatching {
            val now = System.currentTimeMillis()
            val list = (WatchAlert.read(prefs(c).getString("alerts", null)) + WatchAlert("$now-${title.hashCode()}", title.trim(), text, what.key, now)).takeLast(WatchAlert.KEEP)
            prefs(c).edit().putString("alerts", WatchAlert.json(list)).apply()
            Wearable.getDataClient(c).putDataItem(
                PutDataMapRequest.create(WatchAlert.PATH).apply { dataMap.putString("json", WatchAlert.json(list)) }.asPutDataRequest().setUrgent(),
            )
        }
    }

    /** Whether a watch with the app on it is allowed to show alerts. If it's taken off the watch, the phone's are copied over again. */
    fun look(c: Context) {
        runCatching {
            Wearable.getCapabilityClient(c).getCapability(WatchNote.SHOWS_ALERTS, CapabilityClient.FILTER_ALL)
                .addOnSuccessListener { i -> prefs(c).edit().putBoolean("shows", i.nodes.isNotEmpty()).apply() }
        }
    }
}

/** Android wakes this when the watch asks for the newest numbers, even with the app closed. */
class WatchLink : WearableListenerService() {
    override fun onMessageReceived(m: MessageEvent) {
        if (m.path != WatchNote.ASK) return
        val o = runCatching { JSONObject(String(m.data)) }.getOrNull() ?: return
        val due = Watch.due(o.optBoolean("looking"), BankAlerts.age(this))
        Watch.answer(this, due, o.optLong("id"))
        if (due) WalletCheckWorker.now(this)
    }

    override fun onCapabilityChanged(i: CapabilityInfo) = Watch.look(this)
}
