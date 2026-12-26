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
data class WalletNow(val left: Double?, val payday: LocalDate?, val at: Instant?, val recent: List<Recent> = emptyList())

/** One of the last few purchases. [amount] is minus for money out; [day] is yyyy-MM-dd. */
data class Recent(val name: String, val amount: Double, val day: String)

/** The widget's words. Labels and numbers only. */
object WidgetText {
    private const val OLD_HOURS = 5L
    const val ROWS = 5

    fun money(n: Double?): String {
        if (n == null) return "$ –"
        val r = abs(n).roundToLong()
        return (if (n < 0 && r > 0) "−$" else "$") + String.format(Locale.US, "%,d", r)
    }

    /** Plus is money in, minus is money out. */
    fun signed(n: Double): String = (if (n > 0) "+$" else "−$") + String.format(Locale.US, "%,.2f", abs(n))

    /** Old numbers say how old they are; fresh ones say nothing. */
    fun old(now: WalletNow, clock: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String {
        val at = now.at ?: return ""
        if (ChronoUnit.HOURS.between(at, clock) < OLD_HOURS) return ""
        val t = at.atZone(zone)
        val today = t.toLocalDate() == clock.atZone(zone).toLocalDate()
        return "as of " + t.format(DateTimeFormatter.ofPattern(if (today) "h:mm a" else "EEE h a", Locale.US))
    }

    /** When the newest thing in it happened. */
    fun updated(at: Instant?, clock: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String {
        val t = at?.atZone(zone) ?: return ""
        if (ChronoUnit.MINUTES.between(at, clock) < 2) return "Updated just now"
        val today = t.toLocalDate() == clock.atZone(zone).toLocalDate()
        return "Updated " + t.format(DateTimeFormatter.ofPattern(if (today) "h:mm a" else "EEE h:mm a", Locale.US))
    }

    fun until(now: WalletNow, today: LocalDate = LocalDate.now()): String {
        val n = ChronoUnit.DAYS.between(today, now.payday ?: return "Left until payday")
        return "Left until payday" + when {
            n <= 0 -> ""
            n == 1L -> " · 1 day"
            else -> " · $n days"
        }
    }

    /** The same, short enough for the watch. */
    fun payday(now: WalletNow, today: LocalDate = LocalDate.now()): String {
        val n = ChronoUnit.DAYS.between(today, now.payday ?: return "")
        return if (n <= 0) "Payday" else if (n == 1L) "1 day to payday" else "$n days to payday"
    }

    fun day(day: String, today: LocalDate = LocalDate.now()): String {
        val d = runCatching { LocalDate.parse(day) }.getOrNull() ?: return ""
        return when (ChronoUnit.DAYS.between(d, today)) {
            0L -> "Today"
            1L -> "Yesterday"
            else -> d.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US))
        }
    }

    /** The bank's pop-ups the page doesn't show yet go first; the rest is the page's own list, newest day first. */
    fun recent(waiting: List<Recent>, page: List<Recent>): List<Recent> =
        (waiting.reversed() + page).sortedByDescending { it.day }.take(ROWS)

    /** How many purchases fit under the number once the widget is made tall, in dp. Fewer than three isn't worth it. */
    fun rows(height: Float): Int = ((height - 76) / 40).toInt().coerceIn(0, ROWS).let { if (it < 3) 0 else it }
}
