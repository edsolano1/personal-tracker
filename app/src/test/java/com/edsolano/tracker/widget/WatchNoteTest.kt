package com.edsolano.tracker.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/** Made-up numbers. */
class WatchNoteTest {
    private val note = WatchNote(
        WalletNow(420.5, LocalDate.parse("2026-01-09"), Instant.parse("2026-01-05T15:00:00Z"), listOf(Recent("Corner Cafe", -12.4, "2026-01-05"), Recent("Pat", 20.0, "2026-01-04"))),
        600.0, listOf(Need("Groceries", 42.0), Need("Gas", -5.0)), Instant.parse("2026-01-05T16:20:00Z"),
    )

    @Test fun whatThePhoneSendsIsWhatTheWatchReads() {
        assertEquals(note, WatchNote.read(note.json()))
        val bare = WatchNote(WalletNow(-3.0, null, null), 0.0)
        assertEquals(bare, WatchNote.read(bare.json()))
    }

    @Test fun aBadOneNeverReplacesAGoodOne() {
        assertNull(WatchNote.read(null))
        assertNull(WatchNote.read("nope"))
        assertNull(WatchNote.read("{}"))
    }

    @Test fun theRingIsHowMuchIsLeft() {
        fun fill(left: Double?, of: Double) = WatchNote(WalletNow(left, null, null), of).fill
        assertEquals(.7f, fill(420.0, 600.0), .001f)
        assertEquals(1f, fill(700.0, 600.0), 0f)
        assertEquals(1f, fill(5.0, 0.0), 0f)
        assertEquals(0f, fill(0.0, 600.0), 0f)
        assertEquals(0f, fill(-20.0, 600.0), 0f)
        assertEquals(0f, fill(null, 600.0), 0f)
    }

    @Test fun theWatchFaceOnlyFitsSeven() {
        for (n in listOf(0.0, 7.0, 420.5, 1553.0, -43.0, -1553.0, 99999.0, -12345.0, 250000.0, null)) assert(WatchNote.short(n).length <= 7) { WatchNote.short(n) }
        assertEquals("$421", WatchNote.short(420.5))
        assertEquals("−$12K", WatchNote.short(-12345.0))
    }

    @Test fun saysWhenTheNewestThingHappened() {
        val utc = java.time.ZoneOffset.UTC
        fun said(at: String?) = WidgetText.updated(at?.let(Instant::parse), Instant.parse("2026-01-05T16:21:00Z"), utc)
        assertEquals("Updated just now", said("2026-01-05T16:20:00Z"))
        assertEquals("Updated 3:05 PM", said("2026-01-05T15:05:00Z"))
        assertEquals("Updated Sun 9:00 AM", said("2026-01-04T09:00:00Z"))
        assertEquals("", said(null))
    }

    private val h = 60 * 60 * 1000L
    private fun alert(id: String, at: Long) = WatchAlert(id, "Corner Cafe · $12.40", "About $408 left to spend", "out", at)

    @Test fun alertsArriveTheWayTheyWereSent() {
        val list = List(7) { alert("$it", it * 1000L) }
        assertEquals(list.takeLast(5), WatchAlert.read(WatchAlert.json(list)))
        assertEquals(emptyList<WatchAlert>(), WatchAlert.read("nope"))
        assertEquals(emptyList<WatchAlert>(), WatchAlert.read(null))
    }

    @Test fun eachAlertBuzzesOnceAndOldOnesDont() {
        val now = 100 * h
        val list = listOf(alert("old", now - 13 * h), alert("b", now - 1000), alert("a", now - 2000))
        assertEquals(listOf("a", "b"), WatchAlert.news(list, emptySet(), now).map { it.id })
        assertEquals(listOf("b"), WatchAlert.news(list, setOf("a"), now).map { it.id })
    }

    @Test fun lookingReadsTheWalletAgain() {
        val due = com.edsolano.tracker.wallet.Watch::due
        assertEquals(listOf(true, true, false), listOf(-1L, 61_000L, 30_000L).map { due(true, it) })
        assertEquals(listOf(true, false, true), listOf(-1L, 5 * 60_000L, 21 * 60_000L).map { due(false, it) })
    }

    @Test fun daysToPayday() {
        val today = LocalDate.parse("2026-01-05")
        fun said(d: String?) = WidgetText.payday(WalletNow(1.0, d?.let(LocalDate::parse), null), today)
        assertEquals("4 days to payday", said("2026-01-09"))
        assertEquals("1 day to payday", said("2026-01-06"))
        assertEquals("Payday", said("2026-01-05"))
        assertEquals("", said(null))
    }
}
