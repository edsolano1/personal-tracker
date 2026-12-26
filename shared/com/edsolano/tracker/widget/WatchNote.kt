package com.edsolano.tracker.widget

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate

/** Groceries or gas, and what's left of it. */
data class Need(val name: String, val left: Double)

/**
 * What the phone hands the watch (his ask, 2026-12-26). [of] is the most the wallet has had this paycheck, so the
 * ring around the number can show how much of it is left. [last] is the newest thing it knows: when the page's numbers
 * were made, or a purchase the bank's app reported after that. Both apps read and write it here, so they can't disagree.
 */
data class WatchNote(val now: WalletNow, val of: Double, val needs: List<Need> = emptyList(), val last: Instant? = null) {
    /** How much of the ring is filled, 0 to 1. */
    val fill: Float get() = (now.left ?: 0.0).let { if (it <= 0) 0f else if (of <= it) 1f else (it / of).toFloat() }

    fun json(): String = JSONObject().put("of", of)
        .apply {
            now.left?.let { put("left", it) }
            now.payday?.let { put("payday", "$it") }
            now.at?.let { put("at", "$it") }
            last?.let { put("last", "$it") }
        }
        .put("needs", JSONArray(needs.map { JSONObject().put("n", it.name).put("a", it.left) }))
        .put("recent", JSONArray(now.recent.map { JSONObject().put("m", it.name).put("a", it.amount).put("d", it.day) }))
        .toString()

    companion object {
        const val PATH = "/wallet"

        /** The watch asking the phone for the newest numbers, and what it can do that the phone should know about. */
        const val ASK = "/ask-wallet"
        const val SHOWS_ALERTS = "wallet_alerts"

        /** Null when it can't be read, so a bad one never replaces a good one. */
        fun read(json: String?): WatchNote? = runCatching {
            val o = JSONObject(json!!)
            fun <T> list(k: String, each: (JSONObject) -> T) = o.optJSONArray(k)?.let { a -> List(a.length()) { each(a.getJSONObject(it)) } }.orEmpty()
            WatchNote(
                WalletNow(
                    o.getDouble("left"),
                    runCatching { LocalDate.parse(o.getString("payday")) }.getOrNull(),
                    runCatching { Instant.parse(o.getString("at")) }.getOrNull(),
                    list("recent") { Recent(it.getString("m"), it.getDouble("a"), it.getString("d")) },
                ),
                o.optDouble("of", 0.0),
                list("needs") { Need(it.getString("n"), it.getDouble("a")) },
                runCatching { Instant.parse(o.getString("last")) }.getOrNull(),
            )
        }.getOrNull()

        /** The number for a spot on the watch face, which only fits seven characters. */
        fun short(n: Double?): String {
            val s = WidgetText.money(n)
            return if (s.length <= 7) s else WidgetText.money(n!! / 1000) + "K"
        }
    }
}
