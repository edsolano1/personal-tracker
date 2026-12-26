package com.edsolano.tracker.wallet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class BalancesTest {
    private val json = """{"at":"2026-01-05T07:56:03-07:00",
        "cash":[{"n":"Checking","a":2000.5},{"n":"Savings","a":1000},{"n":"Bills","a":500},{"n":"Fun","a":100}],
        "cards":[{"n":"Card one","a":300.4},{"n":"Card two","a":20.2}],
        "invest":[{"n":"401k","a":5000},{"n":"Roth","a":700}]}"""

    @Test fun totalIsOnlyTheBankAccounts() = assertEquals(3600.5, Balances.read(json)!!.total, 0.001)

    @Test fun cardsAreMinusAndInvestmentsAreOneLine() {
        val l = Balances.lines(Balances.read(json)!!)
        assertEquals(listOf("Checking", "Savings", "Bills", "Fun", "Card one", "Card two", "Investments"), l.map { it.name })
        assertEquals(-300.4, l[4].amount, 0.001)
        assertEquals(5700.0, l.last().amount, 0.001)
    }

    @Test fun tooManyAccountsStillFitAndAddUp() {
        fun many(n: String, k: Int, a: Double) = List(k) { Line("$n $it", a) }
        for (cash in 1..9) for (cards in 0..6) for (inv in 0..2) {
            val a = Accounts(many("Bank", cash, 10.0), many("Card", cards, -1.0), many("Fund", inv, 100.0), null)
            val l = Balances.lines(a)
            assert(l.size <= 8) { "$cash $cards $inv gave ${l.size}" }
            assertEquals(cash * 10.0 - cards + inv * 100.0, l.sumOf { it.amount }, 0.001)
        }
    }

    /** The lock screen gets the short one, and his accounts are never the one that's up there. */
    @Test fun lockedOnlyTheWalletShows() {
        fun which(on: Boolean = true, lock: Boolean = true, locked: Boolean, gone: String? = null, goneLock: String? = null) =
            Balances.which(on, lock, locked, gone, goneLock, "2026-01-05")
        assertEquals(Balances.Which.LOCK, which(locked = true))
        assertEquals(Balances.Which.FULL, which(locked = false))
        assertEquals(Balances.Which.FULL, which(lock = false, locked = true))   // that one hides itself there
        assertEquals(Balances.Which.LOCK, which(on = false, locked = true))
        assertEquals(Balances.Which.NONE, which(on = false, locked = false))
        assertEquals(Balances.Which.LOCK, which(locked = true, gone = "2026-01-05"))
        assertEquals(Balances.Which.NONE, which(locked = false, gone = "2026-01-05"))
        assertEquals(Balances.Which.FULL, which(locked = false, gone = "2026-01-04"))
        assertEquals(Balances.Which.FULL, which(locked = false, goneLock = "2026-01-05"))
    }

    @Test fun aBadPageNeverReplacesAGoodOne() {
        assertNull(Balances.read(null))
        assertNull(Balances.read("nope"))
        assertNull(Balances.read("""{"cash":[],"cards":[]}"""))
    }

    @Test fun swipedAwayItComesBackInTheMorning() {
        val az = ZoneId.of("America/Phoenix")
        assertEquals(LocalDate.parse("2026-01-05"), Balances.day(Instant.parse("2026-01-06T12:59:00Z"), az))  // 5:59 in the morning
        assertEquals(LocalDate.parse("2026-01-06"), Balances.day(Instant.parse("2026-01-06T13:00:00Z"), az))
    }
}
