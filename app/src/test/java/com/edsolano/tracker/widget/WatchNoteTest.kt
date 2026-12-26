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
        600.0, listOf(Need("Groceries", 42.0), Need("Gas", -5.0)),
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

    @Test fun daysToPayday() {
        val today = LocalDate.parse("2026-01-05")
        fun said(d: String?) = WidgetText.payday(WalletNow(1.0, d?.let(LocalDate::parse), null), today)
        assertEquals("4 days to payday", said("2026-01-09"))
        assertEquals("1 day to payday", said("2026-01-06"))
        assertEquals("Payday", said("2026-01-05"))
        assertEquals("", said(null))
    }
}
