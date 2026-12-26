package com.edsolano.tracker.widget

import org.json.JSONArray
import org.json.JSONObject

/**
 * One spending alert on its way to his watch (his ask, 2026-12-26: "i want to see when spending happens, just like
 * my phone notification"). The phone sends its last few each time, so two in a row while the watch is away both arrive.
 */
data class WatchAlert(val id: String, val title: String, val text: String, val kind: String, val at: Long) {
    companion object {
        const val PATH = "/spend"
        const val KEEP = 5
        private const val LATE = 12 * 60 * 60 * 1000L

        fun json(list: List<WatchAlert>): String = JSONArray(
            list.takeLast(KEEP).map { JSONObject().put("id", it.id).put("t", it.title).put("s", it.text).put("k", it.kind).put("at", it.at) },
        ).toString()

        fun read(json: String?): List<WatchAlert> = runCatching {
            val a = JSONArray(json!!)
            List(a.length()) { i -> a.getJSONObject(i).run { WatchAlert(getString("id"), getString("t"), getString("s"), optString("k"), getLong("at")) } }
        }.getOrDefault(emptyList())

        /** The ones the watch hasn't shown yet. One from many hours ago isn't news anymore. */
        fun news(list: List<WatchAlert>, shown: Set<String>, now: Long): List<WatchAlert> =
            list.filter { it.id !in shown && now - it.at < LATE }.sortedBy { it.at }
    }
}
