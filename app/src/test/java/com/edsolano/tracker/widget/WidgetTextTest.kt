package com.edsolano.tracker.widget

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class WidgetTextTest {
    private val zone = ZoneId.of("America/Phoenix")
    private fun now(at: String? = null) =
        WalletNow(100.0, LocalDate.parse("2026-01-02"), LocalDate.parse("2026-01-16"), at?.let(Instant::parse))

    @Test fun moneyMatchesThePage() {
        assertEquals("$1,235", WidgetText.money(1234.5))
        assertEquals("−$57", WidgetText.money(-57.49))
        assertEquals("$0", WidgetText.money(-0.4))
        assertEquals("$ –", WidgetText.money(null))
    }

    @Test fun daysUntilPayday() {
        assertEquals("14 days", WidgetText.days(now(), LocalDate.parse("2026-01-02")))
        assertEquals("1 day", WidgetText.days(now(), LocalDate.parse("2026-01-15")))
        assertEquals("Payday", WidgetText.days(now(), LocalDate.parse("2026-01-16")))
        assertEquals("", WidgetText.days(now(), LocalDate.parse("2026-01-17")))
        assertEquals("", WidgetText.days(WalletNow(1.0, null, null, null)))
    }

    @Test fun oldNumbersSayHowOld() {
        val at = "2026-01-05T16:05:00Z"  // 9:05 in the morning in Phoenix
        assertEquals("Left until payday", WidgetText.label(now(at), Instant.parse("2026-01-05T20:00:00Z"), zone))
        assertEquals("Left, as of 9:05 AM", WidgetText.label(now(at), Instant.parse("2026-01-05T22:00:00Z"), zone))
        assertEquals("Left, as of Mon 9 AM", WidgetText.label(now(at), Instant.parse("2026-01-07T22:00:00Z"), zone))
        assertEquals("Left until payday", WidgetText.label(now()))
    }

    @Test fun theWalletRollsFromPaydayToPayday() {
        assertEquals(0f, WidgetText.along(now(), LocalDate.parse("2026-01-02"))!!, 0.001f)
        assertEquals(.5f, WidgetText.along(now(), LocalDate.parse("2026-01-09"))!!, 0.001f)
        assertEquals(1f, WidgetText.along(now(), LocalDate.parse("2026-01-20"))!!, 0.001f)
        assertEquals(null, WidgetText.along(WalletNow(1.0, null, null, null), LocalDate.now()))
    }
}
