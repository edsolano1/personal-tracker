package com.edsolano.tracker.wallet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Made-up pop-ups in the shapes banks commonly use; not copied from a real account. */
class BankTextTest {
    @Test
    fun groceriesAndGasAreToldApart() {
        assertEquals("Groceries", BankText.kind("Costco Wholesale", emptyList()))
        assertEquals("Gas", BankText.kind("CHEVRON 0091", emptyList()))
        assertEquals(null, BankText.kind("In-N-Out Burger", emptyList()))
        // What the wallet filed it under last time wins.
        val gas = Charge("1", "Costco", "COSTCO GAS", 40.0, "2026-12-01", "Gas")
        assertEquals("Gas", BankText.kind("Costco", listOf(gas)))
        assertEquals(null, BankText.kind("Costco", listOf(gas.copy(category = "Shopping"))))
    }

    private fun reads(title: String, body: String, merchant: String, amount: Double) =
        assertEquals(Purchase(merchant, amount), BankText.parse(title, body))

    @Test fun readsPurchases() {
        reads("Chase", "You made a $12.40 transaction with IN-N-OUT on Dec 20, 2026 at 1:02 PM ET.", "In-N-Out", 12.40)
        reads("Transaction alert", "Credit Card (...1111): You made a $8.15 transaction with MCDONALD'S F1234.", "Mcdonald's", 8.15)
        reads("Chase", "You made an online, phone, or mail transaction of $1,025.00 with AMAZON.COM on Dec 1", "Amazon.com", 1025.0)
        reads("", "Your $30.00 debit card transaction with Corner Cafe is more than the $0.00 amount in your settings", "Corner Cafe", 30.0)
        reads("Ally", "Your debit card ending in 1111 was used for $12.50 at Blue Door Books.", "Blue Door Books", 12.5)
        reads("Card", "A purchase of $9.99 was made at CORNER STORE using your card ending in 1111", "Corner Store", 9.99)
        reads("You made a $5.00 purchase", "at Coffee Place", "Coffee Place", 5.0)
        reads("Card", "You spent $20 at Joe's Pizza", "Joe's Pizza", 20.0)
    }

    /** Barclays reports a charge when it posts, days later, with the day it happened. */
    @Test fun lateReportsAreReadAndNotCountedTwice() {
        val text = "Hi Pat, Your purchase on 3/14/2026 for $6.50 from CORNER CAFE #1234 was posted to your Card account. " +
            "As a reminder, you asked us to let you know when a purchase of more than $1.00 posts to your account."
        val buy = BankText.parse("New purchase activity", text)!!
        assertEquals(Purchase("Corner Cafe", 6.5, "2026-03-14"), buy)
        fun counted(c: Charge, b: Purchase = buy) = BankText.counted(b, listOf(c), "2026-03-19")
        assertTrue(counted(charge("a", "Corner Cafe", 6.5, "2026-03-14")))
        assertTrue(counted(charge("a", "Corner Cafe", 6.5, "2026-03-15")))
        assertFalse(counted(charge("a", "Corner Cafe", 6.5, "2026-03-02")))
        assertFalse(counted(charge("a", "Corner Cafe", 7.5, "2026-03-14")))
        assertFalse(counted(charge("a", "Another Store", 6.5, "2026-03-14")))
        // No day in the message: the last week.
        assertTrue(counted(charge("a", "Corner Cafe", 6.5, "2026-03-14"), Purchase("Corner Cafe", 6.5)))
        assertFalse(counted(charge("a", "Corner Cafe", 6.5, "2026-03-09"), Purchase("Corner Cafe", 6.5)))
    }

    @Test fun readsTapToPay() {
        fun tap(body: String, title: String = "Some Card") = BankText.tap(title, body)
        assertEquals(Purchase("Corner Cafe", 12.4), tap("CORNER CAFE $12.40"))
        assertEquals(Purchase("Corner Cafe", 12.4), tap("CORNER CAFE #1234 USD 12.40"))
        assertEquals(Purchase("Corner Cafe", 12.4), tap("CORNER CAFE\n$12.40"))
        assertEquals(Purchase("Corner Cafe", 12.4), tap("$12.40\nCORNER CAFE"))
        assertEquals(Purchase("Corner Cafe", 12.4), tap("Corner Cafe: US$12.40"))
        assertEquals(Purchase("Corner Cafe", 1012.4), tap("You paid $1,012.40 at CORNER CAFE on Dec 20"))
        assertEquals(Purchase("7-Eleven", 2.0), tap("7-ELEVEN 34567 $2.00", "Visa •••• 1111"))
        listOf(
            "Refund CORNER CAFE $12.40", "CORNER CAFE $12.40 declined", "Earn $5.00", "Get $10.00", "New buds for $99.99",
            "5% cash back on $100.00", "$12.40", "CORNER CAFE $12.40\nBOOK STORE $5.00", "Your card was added", "Did you pay CORNER CAFE $12.40?",
            "Payment canceled CORNER CAFE $12.40", "Your limit is $500.00",
        ).forEach { assertNull(it, tap(it)) }
    }

    /** Tap to pay and then the card's own app: one purchase. */
    @Test fun aTapIsNotCountedTwice() {
        val min = 60_000L
        val a = told("Corner Cafe", 12.4).copy(at = 0, from = setOf(BankText.TAP))
        fun twin(m: String, amount: Double, from: String, now: Long, t: Told = a) = BankText.twin(listOf(t), Purchase(m, amount), from, now)
        assertEquals(a, twin("CORNER CAFE", 12.4, "Chase", 5 * min))
        assertEquals(a, twin("CORNER CAFE", 12.4, "Chase", 600 * min))
        assertEquals(a, twin("TST*CCAFE", 12.4, "Chase", 5 * min))
        assertNull(twin("TST*CCAFE", 12.4, "Chase", 60 * min))
        assertNull(twin("Corner Cafe", 12.4, "Chase", 3000 * min))
        assertNull(twin("Corner Cafe", 13.4, "Chase", 5 * min))
        // Two taps for the same amount are two purchases, and so is a third thing once both apps have reported it.
        assertNull(twin("Corner Cafe", 12.4, BankText.TAP, 5 * min))
        assertNull(twin("Corner Cafe", 12.4, "Chase", 5 * min, a.copy(from = setOf(BankText.TAP, "Chase"))))
        assertEquals("Chase", BankText.twin(listOf(a.copy(from = setOf("Chase"))), Purchase("Corner Cafe", 12.4), BankText.TAP, min)?.from?.single())
    }

    @Test fun aGasPumpsHoldIsNotAPurchase() {
        assertTrue(BankText.hold(1.0, "Gas"))
        assertTrue(BankText.hold(175.0, "Gas"))
        assertFalse(BankText.hold(38.27, "Gas"))
        assertFalse(BankText.hold(40.0, "Gas"))
        assertFalse(BankText.hold(100.0, "Groceries"))
    }

    @Test fun aStoresPumpIsGasNotGroceries() {
        val food = listOf(charge("a", "Costco", 90.0, cat = "Groceries"))
        assertEquals("Gas", BankText.kind("COSTCO GAS", food))
        assertEquals("Costco Gas", BankText.name("Costco Gas", food))
        assertEquals("Groceries", BankText.kind("COSTCO WHSE", food))
        assertEquals("Costco", BankText.name("COSTCO WHSE", food))
        val both = food + charge("b", "Costco Gas", 30.0, cat = "Gas")
        assertEquals("Gas", BankText.kind("Costco Gas", both))
        assertEquals("Groceries", BankText.kind("Costco", both.reversed()))
    }

    @Test fun leavesEverythingElseAlone() {
        listOf(
            "Did you make a $500.00 purchase at BIG STORE? Reply YES or NO",
            "Your $50.00 transaction with BIG STORE was declined",
            "Suspicious charge of $50.00 at BIG STORE",
            "Pat sent you $28.00 with Zelle",
            "Your $250.00 payment to your credit card is scheduled",
            "Refund of $20.00 for your purchase at BIG STORE",
            "Earn 5% on a $50.00 purchase at BIG STORE",
            "Your statement is ready. Balance $1,000.00",
            "Direct deposit of $1,500.00 posted to your account",
            "Your one-time passcode is 123456",
            "Your account balance is below $100.00",
            "You withdrew $40.00 at an ATM",
        ).forEach { assertNull(it, BankText.parse("Bank", it)) }
    }

    @Test fun onlyBankApps() {
        assertEquals("Chase", BankText.bank("com.chase.sig.android"))
        assertEquals("Ally", BankText.bank("com.ally.MobileBanking"))
        assertEquals(BankText.TAP, BankText.bank("com.samsung.android.spay"))
        assertNull(BankText.bank("com.samsung.android.messaging"))
        assertNull(BankText.bank("com.google.android.gm"))
    }

    @Test fun urgentMessagesStillMakeNoise() {
        assertTrue(BankText.urgent("Did you make this purchase"))
        assertTrue(BankText.urgent("Your card was declined"))
        assertFalse(BankText.urgent("Your statement is ready"))
    }

    private fun told(m: String, a: Double, env: Boolean = false, known: Set<String> = emptySet()) =
        Told(m, a, 0, "2026-12-20", env, known)

    private fun charge(id: String, m: String, a: Double, day: String = "2026-12-20", cat: String = "Food And Drink") =
        Charge(id, m, m, a, day, cat)

    private fun waiting(t: Told, vararg c: Charge) = BankText.waiting(listOf(t), c.toList()).size

    @Test fun chargeOnThePageSettlesItsAlert() {
        assertEquals(0, waiting(told("In-N-Out", 12.40), charge("a", "In-N-Out Burger", 12.40)))
        // A tip added afterward.
        assertEquals(0, waiting(told("Corner Cafe", 30.0), charge("a", "Corner Cafe", 36.0)))
        // The bank and Plaid can name a store differently; the exact amount is enough.
        assertEquals(0, waiting(told("SP Shop", 41.17), charge("a", "Logitech", 41.17)))
        assertEquals(1, waiting(told("In-N-Out", 12.40), charge("a", "Dunkin'", 5.0)))
    }

    @Test fun oneChargeSettlesOnlyOneAlert() {
        val two = listOf(told("Vending", 2.0), told("Vending", 2.0))
        assertEquals(1, BankText.waiting(two, listOf(charge("a", "Vending", 2.0))).size)
    }

    @Test fun olderChargesDontSettleANewAlert() {
        assertEquals(1, waiting(told("Vending", 2.0, known = setOf("a")), charge("a", "Vending", 2.0)))
        assertEquals(1, waiting(told("Vending", 2.0), charge("b", "Vending", 2.0, "2026-12-15")))
        assertEquals(1, waiting(told("Vending", 2.0), charge("c", "Vending", -2.0)))
    }

    @Test fun leftTakesOffOnlyWhatThePageHasNotSeen() {
        val w = listOf(told("In-N-Out", 12.40), told("Chevron", 40.0, env = true))
        assertEquals(359.60, BankText.left(372.0, w), 0.001)
    }

    /** $200 for groceries: the part past it comes off his number, whatever was over already, and gas has its own. */
    @Test fun aBrokenBudgetComesOffRightAway() {
        val needs = mapOf("Groceries" to 200.0, "Gas" to 50.0)
        fun left(needs: Map<String, Double>, vararg t: Told) = BankText.left(400.0, t.toList(), emptyList(), needs)
        val trip = told("Safeway", 230.5, env = true)
        assertEquals(400.0, left(needs, told("Safeway", 180.0, env = true)), 0.001)
        assertEquals(369.5, left(needs, trip), 0.001)
        assertEquals(369.5, left(needs, told("Safeway", 130.5, env = true), told("Kroger", 100.0, env = true)), 0.001)
        assertEquals(369.5 - 50 - 12.25, left(needs, trip, told("Chevron", 100.0, env = true), told("In-N-Out", 12.25)), 0.001)
        // Already $10 over on the page, which its own number has counted.
        assertEquals(390.0, left(mapOf("Groceries" to -10.0), told("Safeway", 10.0, env = true)), 0.001)
        assertEquals(30.5, BankText.hit(200.0, 230.5), 0.001)
        assertEquals(0.0, BankText.hit(200.0, 200.0), 0.001)
        assertEquals(12.0, BankText.hit(-10.0, 12.0), 0.001)
        // The page didn't say what's left, so nothing is guessed.
        assertEquals(400.0, left(emptyMap(), trip), 0.001)
    }

    @Test fun eachKindOfAlertHasItsOwnPicture() {
        assertEquals(Occasion.HIT, Occasion.of("hit"))
        assertEquals(Occasion.BALANCE, Occasion.of("something new"))
        assertEquals(Occasion.entries.size, Occasion.entries.map { it.icon }.toSet().size)
    }

    @Test fun groceriesAndGasHaveTheirOwnMoney() {
        assertTrue(BankText.envelope("Chevron", emptyList()))
        assertFalse(BankText.envelope("In-N-Out", emptyList()))
        // What the wallet called it last time wins.
        assertFalse(BankText.envelope("Costco", listOf(charge("a", "Costco", 90.0, cat = "Shopping"))))
        assertTrue(BankText.envelope("Corner Market", listOf(charge("a", "Corner Market", 9.0, cat = "Groceries"))))
    }

    @Test fun laterCheckDoesntRepeatAnAlert() {
        val t = listOf(told("In-N-Out", 12.40))
        assertTrue(BankText.alreadyTold(t, "In-N-Out Burger", 6.20)) // his half
        assertTrue(BankText.alreadyTold(t, "Something Else", 12.40))
        assertFalse(BankText.alreadyTold(t, "In-N-Out", 40.0))
        assertFalse(BankText.alreadyTold(t, "Dunkin'", 5.0))
    }
}
