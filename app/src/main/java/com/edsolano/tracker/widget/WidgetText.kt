package com.edsolano.tracker.widget

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** What's in the wallet: [left] is null until the page has been read once, [at] is when its numbers were made. */
data class WalletNow(val left: Double?, val from: LocalDate?, val payday: LocalDate?, val at: Instant?)

/** The widget's words. Labels and numbers only. */
object WidgetText {
    private const val OLD_HOURS = 5L

    fun money(n: Double?): String {
        if (n == null) return "$ –"
        val r = abs(n).roundToLong()
        return (if (n < 0 && r > 0) "−$" else "$") + String.format(Locale.US, "%,d", r)
    }

    /** Old numbers say how old they are. */
    fun label(now: WalletNow, clock: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String {
        val at = now.at ?: return "Left until payday"
        if (ChronoUnit.HOURS.between(at, clock) < OLD_HOURS) return "Left until payday"
        val t = at.atZone(zone)
        val today = t.toLocalDate() == clock.atZone(zone).toLocalDate()
        return "Left, as of " + t.format(DateTimeFormatter.ofPattern(if (today) "h:mm a" else "EEE h a", Locale.US))
    }

    fun days(now: WalletNow, today: LocalDate = LocalDate.now()): String {
        val n = ChronoUnit.DAYS.between(today, now.payday ?: return "")
        return when {
            n < 0 -> ""
            n == 0L -> "Payday"
            n == 1L -> "1 day"
            else -> "$n days"
        }
    }

    /** How far along the paycheck is, 0 to 1. Null when the page hasn't said. */
    fun along(now: WalletNow, today: LocalDate): Float? {
        val from = now.from ?: return null
        val span = ChronoUnit.DAYS.between(from, now.payday ?: return null)
        if (span <= 0) return null
        return (ChronoUnit.DAYS.between(from, today).toFloat() / span).coerceIn(0f, 1f)
    }
}
