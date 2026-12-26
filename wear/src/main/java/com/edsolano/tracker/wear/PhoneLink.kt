package com.edsolano.tracker.wear

import android.content.ComponentName
import android.content.Context
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.edsolano.tracker.widget.WatchNote
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService

/** The last thing the phone said, kept on the watch so the number is there without the phone nearby. */
object Store {
    private fun prefs(c: Context) = c.getSharedPreferences("wallet", Context.MODE_PRIVATE)

    fun read(c: Context): WatchNote? = WatchNote.read(prefs(c).getString("note", null))

    /** Keeps it and puts it on the watch face. False when it couldn't be read. */
    fun save(c: Context, json: String?): Boolean {
        if (WatchNote.read(json) == null) return false
        prefs(c).edit().putString("note", json).apply()
        ComplicationDataSourceUpdateRequester.create(c, ComponentName(c, WalletSpot::class.java)).requestUpdateAll()
        return true
    }

    fun text(item: DataItem): String? = runCatching { DataMapItem.fromDataItem(item).dataMap.getString("json") }.getOrNull()

    /** What the phone sent before this app was here to hear it. [done] always runs. */
    fun pull(c: Context, done: () -> Unit) {
        runCatching {
            Wearable.getDataClient(c).dataItems.addOnCompleteListener { t ->
                runCatching {
                    t.result.use { items -> items.firstOrNull { it.uri.path == WatchNote.PATH }?.let { save(c, text(it)) } }
                }
                done()
            }
        }.onFailure { done() }
    }
}

/** Android wakes this when the phone sends a new number. */
class PhoneLink : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        events.filter { it.type == DataEvent.TYPE_CHANGED && it.dataItem.uri.path == WatchNote.PATH }
            .forEach { Store.save(this, Store.text(it.dataItem)) }
    }
}
