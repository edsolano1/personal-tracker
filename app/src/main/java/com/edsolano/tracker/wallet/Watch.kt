package com.edsolano.tracker.wallet

import android.content.Context
import com.edsolano.tracker.widget.WatchNote
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable

/** Keeps the wallet number on his watch current (his ask, 2026-12-26). */
object Watch {
    private var sent = ""

    /** Only when something on the watch would change. Android holds on to it until the watch is near. */
    @Synchronized
    fun send(c: Context) {
        runCatching {
            val json = BankAlerts.watch(c)?.json() ?: return
            if (json == sent) return
            val r = PutDataMapRequest.create(WatchNote.PATH).apply { dataMap.putString("json", json) }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(c).putDataItem(r).addOnSuccessListener { sent = json }
        }
    }
}
