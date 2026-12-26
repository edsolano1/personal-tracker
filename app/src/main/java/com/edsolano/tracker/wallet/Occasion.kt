package com.edsolano.tracker.wallet

import com.edsolano.tracker.R

/**
 * Each kind of alert has its own picture and color (his ask, 2026-12-26), so the status bar says what happened
 * before he reads it. Red is money gone, green is money in, and the balances always wear the wallet.
 */
enum class Occasion(val key: String, val icon: Int, val color: Int) {
    BALANCE("", R.drawable.ic_stat, 0xFF1F6E48.toInt()),
    OUT("out", R.drawable.ic_out, 0xFFB3261E.toInt()),
    IN("in", R.drawable.ic_in, 0xFF1E8E4E.toInt()),
    HIT("hit", R.drawable.ic_hit, 0xFFB3261E.toInt()),
    MOVE("move", R.drawable.ic_move, 0xFF2F5D8C.toInt()),
    RETURN("return", R.drawable.ic_return, 0xFF8A5A00.toInt()),
    BANK("bank", R.drawable.ic_bank, 0xFF4A5560.toInt()),
    ASK("ask", R.drawable.ic_ask, 0xFF6B4FA0.toInt());

    companion object {
        /** What the wallet page calls it. One it doesn't know yet gets the wallet. */
        fun of(key: String?): Occasion = entries.firstOrNull { it.key == key } ?: BALANCE
    }
}
