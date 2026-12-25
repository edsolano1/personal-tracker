package com.edsolano.tracker.widget

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class WidgetTextTest {
    private val zone = ZoneId.of("America/Phoenix")
    private fun now(at: String? = null) = WalletNow(100.0, LocalDate.parse("2026-01-16"), at?.let(Instant::parse))

    @Test fun moneyMatchesThePage() {
        assertEquals("$1,235", WidgetText.money(1234.5))
        assertEquals("−$57", WidgetText.money(-57.49))
        assertEquals("$0", WidgetText.money(-0.4))
        assertEquals("$ –", WidgetText.money(null))
    }

    @Test fun plusIsMoneyInAndMinusIsMoneyOut() {
        assertEquals("−$12.50", WidgetText.signed(-12.5))
        assertEquals("+$1,000.00", WidgetText.signed(1000.0))
    }

    @Test fun daysUntilPayday() {
        assertEquals("Left until payday · 14 days", WidgetText.until(now(), LocalDate.parse("2026-01-02")))
        assertEquals("Left until payday · 1 day", WidgetText.until(now(), LocalDate.parse("2026-01-15")))
        assertEquals("Left until payday", WidgetText.until(now(), LocalDate.parse("2026-01-16")))
        assertEquals("Left until payday", WidgetText.until(WalletNow(1.0, null, null)))
    }

    @Test fun onlyOldNumbersSayHowOld() {
        val at = "2026-01-05T16:05:00Z"  // 9:05 in the morning in Phoenix
        assertEquals("", WidgetText.old(now(at), Instant.parse("2026-01-05T20:00:00Z"), zone))
        assertEquals("as of 9:05 AM", WidgetText.old(now(at), Instant.parse("2026-01-05T22:00:00Z"), zone))
        assertEquals("as of Mon 9 AM", WidgetText.old(now(at), Instant.parse("2026-01-07T22:00:00Z"), zone))
        assertEquals("", WidgetText.old(now()))
    }

    @Test fun daysReadLikeADay() {
        val today = LocalDate.parse("2026-01-05")
        assertEquals("Today", WidgetText.day("2026-01-05", today))
        assertEquals("Yesterday", WidgetText.day("2026-01-04", today))
        assertEquals("Sat, Jan 3", WidgetText.day("2026-01-03", today))
        assertEquals("", WidgetText.day("soon", today))
    }

    @Test fun theBanksPopUpsGoFirstAndOnlyFiveShow() {
        fun r(n: String, day: Int) = Recent(n, -1.0, "2026-01-0$day")
        val page = listOf(r("a", 5), r("b", 4), r("c", 4), r("d", 3), r("e", 2))
        assertEquals(listOf("new", "early", "a", "b", "c"), WidgetText.recent(listOf(r("early", 5), r("new", 5)), page).map { it.name })
        assertEquals(listOf("a", "late", "b", "c", "d"), WidgetText.recent(listOf(r("late", 4)), page).map { it.name })
        assertEquals(page, WidgetText.recent(emptyList(), page))
    }

    @Test fun aTallWidgetHasRoomForTheList() {
        assertEquals(0, WidgetText.rows(64f))
        assertEquals(0, WidgetText.rows(180f))
        assertEquals(3, WidgetText.rows(200f))
        assertEquals(5, WidgetText.rows(280f))
        assertEquals(5, WidgetText.rows(600f))
    }
}
