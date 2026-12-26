package com.edsolano.tracker.wallet

/** A purchase read out of a bank app's pop-up. [day] is set when the bank says which day it was (yyyy-MM-dd): it can be days ago. */
data class Purchase(val merchant: String, val amount: Double, val day: String? = null)

/** A purchase he's already been told about, kept until the wallet page shows it too. */
data class Told(val merchant: String, val amount: Double, val at: Long, val day: String, val envelope: Boolean, val known: Set<String>)

/** A charge the wallet page shows. [spent] is positive for money out; [day] is yyyy-MM-dd. */
data class Charge(val id: String, val merchant: String, val raw: String, val spent: Double, val day: String, val category: String)

/** The reading and matching rules, with no Android in them so they can be tested. */
object BankText {
    /** The bank's name when the pop-up came from one of his bank apps, else null (ignored). */
    fun bank(pkg: String): String? {
        val p = pkg.lowercase()
        return when {
            p.startsWith("com.chase.") -> "Chase"
            p.startsWith("com.ally.") -> "Ally"
            "barclay" in p -> "Barclays"
            else -> null
        }
    }

    // Never treated as a purchase, whatever else the text says. The bank's pop-up stays put.
    private val NOT_A_PURCHASE = Regex(
        "\\?|\\b(declined|denied|not approved|unable to|suspicious|unusual|fraud|verify|passcode|one-time|did you|reply|" +
            "refund(ed)?|returned|reversed|credited|zelle|transfer(red)?|deposit(ed)?|statement|earn|offers?|password|scheduled)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Worth making noise about even when the bank's own pop-ups are silenced. */
    private val URGENT = Regex(
        "\\?|\\b(declined|denied|suspicious|unusual|fraud|verify|passcode|did you|security|password|locked|overdrawn|overdraft|past due)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun urgent(text: String) = URGENT.containsMatchIn(text)

    private const val AMT = "\\$\\s?(\\d[\\d,]*(?:\\.\\d{2})?)"
    private const val WHERE = "\\b(?:with|at|to)\\s+(.+)"
    private val PATTERNS = listOf(
        // "You made a $12.40 transaction with IN-N-OUT on Dec 20"
        Regex("$AMT\\s+(?:[\\w-]+\\s+){0,4}?(?:transaction|purchase|charge)\\b[^$]{0,40}?$WHERE", RegexOption.IGNORE_CASE),
        // "Your debit card was used for $30.00 at X", "A purchase of $25.00 was made at X"
        Regex("\\b(?:transaction|purchase|charge|charged|spent|used)\\b[^$]{0,60}$AMT[^$]{0,40}?$WHERE", RegexOption.IGNORE_CASE),
    )

    // Barclays waits until a charge posts, up to five days later: "Your purchase on 3/14/2026 for $6.50 from CORNER CAFE #1234 was posted to your ... account".
    private val POSTED = Regex("\\bpurchase on (\\d{1,2})/(\\d{1,2})/(\\d{4}) for $AMT from (.+)", RegexOption.IGNORE_CASE)

    // Where the store's name stops.
    private val END = Regex(
        "\\s+(?:on\\s+(?:\\d|jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec|mon|tue|wed|thu|fri|sat|sun)|using\\b|with your\\b|from your\\b|on your\\b|" +
            "ending\\b|is (?:more|above|over|greater)\\b|was\\b|has\\b|exceed)|[.!;]\\s|[.!;]$|,\\s|\\s\\(|\\s-\\s|\\s\\|\\s",
        RegexOption.IGNORE_CASE,
    )

    private val NO_NAME = Regex("^(a|an|the|your|you)\\b", RegexOption.IGNORE_CASE)

    fun parse(title: String, body: String): Purchase? {
        if (NOT_A_PURCHASE.containsMatchIn("$title\n$body")) return null
        for (raw in listOf(body, "$title $body")) {
            val text = raw.replace(Regex("\\s+"), " ")
            POSTED.find(text)?.let { m ->
                val (mo, d, y, a, rest) = m.destructured
                val merchant = tidy(END.find(rest)?.let { rest.substring(0, it.range.first) } ?: rest)
                val amount = a.replace(",", "").toDoubleOrNull() ?: 0.0
                val day = runCatching { java.time.LocalDate.of(y.toInt(), mo.toInt(), d.toInt()).toString() }.getOrNull()
                if (day != null && amount > 0 && merchant.length in 2..60) return Purchase(merchant, amount, day)
            }
            for (p in PATTERNS) {
                val m = p.find(text) ?: continue
                val amount = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: continue
                val rest = m.groupValues[2]
                val merchant = tidy(END.find(rest)?.let { rest.substring(0, it.range.first) } ?: rest)
                if (amount <= 0 || merchant.length !in 2..60 || NO_NAME.containsMatchIn(merchant)) continue
                return Purchase(merchant, amount)
            }
        }
        return null
    }

    /** "MCDONALD'S F1234" reads as "Mcdonald's"; a name the bank already wrote nicely is left alone. */
    private fun tidy(s: String): String {
        val t = s.trim().replace(Regex("\\s+[#*]?[A-Z]?\\d{3,}.*$"), "").trim(' ', '*', '#', ',')
        if (t != t.uppercase()) return t
        return t.lowercase().replace(Regex("(^|[\\s\\-&/])([a-z])")) { it.groupValues[1] + it.groupValues[2].uppercase() }
    }

    private fun norm(s: String) = s.lowercase().replace("amzn", "amazon").replace(Regex("[^a-z0-9]"), "")

    fun sameStore(a: String, b: String): Boolean {
        val x = norm(a)
        val y = norm(b)
        if (x.length < 4 || y.length < 4) return x.isNotEmpty() && x == y
        return x.startsWith(y) || y.startsWith(x) || (minOf(x.length, y.length) >= 6 && (x in y || y in x))
    }

    private fun isStore(c: Charge, name: String) = sameStore(c.merchant, name) || sameStore(c.raw, name)

    /** The name and category this store had last time, so the alert matches the wallet. */
    fun past(name: String, charges: List<Charge>): Charge? = charges.firstOrNull { it.spent > 0 && isStore(it, name) }

    /**
     * A bank that reports late can be behind the wallet. True when the wallet already counted this one, so it isn't
     * announced or taken off a second time. With no day to go by, the same store and amount in the last week is it.
     */
    fun counted(buy: Purchase, charges: List<Charge>, today: String): Boolean {
        val day = java.time.LocalDate.parse(buy.day ?: today)
        val from = day.minusDays(if (buy.day == null) 7 else 2).toString()
        val to = day.plusDays(if (buy.day == null) 0 else 5).toString()
        return charges.any { Math.abs(it.spent - buy.amount) < 0.005 && it.day in from..to && isStore(it, buy.merchant) }
    }

    private val GAS_OR_GROCERIES = Regex(
        "\\b(fry'?s|safeway|albertsons|kroger|trader joe|sprouts|whole foods|aldi|winco|costco|sam'?s club|" +
            "chevron|shell|circle k|quiktrip|qt|arco|exxon|mobil|76|speedway|gas station)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Groceries and gas have their own money, so they don't lower what's left to spend. */
    fun envelope(name: String, charges: List<Charge>): Boolean =
        past(name, charges)?.let { it.category == "Groceries" || it.category == "Gas" } ?: GAS_OR_GROCERIES.containsMatchIn(name)

    private val GAS = Regex("\\b(chevron|shell|circle k|quiktrip|qt|arco|exxon|mobil|76|speedway|gas station)\\b", RegexOption.IGNORE_CASE)

    /** Which of the two it comes out of, "Groceries" or "Gas", or null when it's spending money. */
    fun kind(name: String, charges: List<Charge>): String? = when {
        !envelope(name, charges) -> null
        else -> past(name, charges)?.category ?: if (GAS.containsMatchIn(name)) "Gas" else "Groceries"
    }

    /**
     * What he's been told about that the wallet page doesn't show yet. Each charge settles one
     * alert: the exact amount first, then the same store for up to 35% more (a tip added later).
     * Charges the page already had when the alert went out can't settle it.
     */
    fun waiting(told: List<Told>, charges: List<Charge>): List<Told> {
        val free = charges.filter { it.spent > 0 }.toMutableList()
        fun settled(t: Told, ok: (Charge) -> Boolean): Boolean {
            val c = free.firstOrNull { it.id !in t.known && it.day >= dayBefore(t.day) && ok(it) } ?: return false
            free.remove(c)
            return true
        }
        fun same(a: Double, b: Double) = Math.abs(a - b) < 0.005
        return told
            .filterNot { t -> settled(t) { same(it.spent, t.amount) && isStore(it, t.merchant) } }
            .filterNot { t -> settled(t) { same(it.spent, t.amount) } }
            .filterNot { t -> settled(t) { isStore(it, t.merchant) && it.spent > t.amount && it.spent <= t.amount * 1.35 } }
    }

    private fun dayBefore(day: String) = java.time.LocalDate.parse(day).minusDays(1).toString()

    /**
     * What's left once the charges the page hasn't seen yet are taken off. Groceries and gas come out of their own
     * money first ([needs]: what the page says is left of each), and only what goes past it comes off this number.
     */
    fun left(page: Double, waiting: List<Told>, charges: List<Charge> = emptyList(), needs: Map<String, Double> = emptyMap()): Double =
        page - waiting.filterNot { it.envelope }.sumOf { it.amount } -
            waiting.filter { it.envelope }.groupBy { kind(it.merchant, charges) }.entries.sumOf { (k, l) ->
                val left = needs[k] ?: return@sumOf 0.0
                hit(left, l.sumOf { it.amount })
            }

    /** How much of a purchase goes past what its budget has left. Below zero, all of it does. */
    fun hit(left: Double, amount: Double): Double = maxOf(0.0, amount - left) - maxOf(0.0, -left)

    /** Whether the wallet's newest charge is one he was already told about. His share can be smaller, a tip can add to it. */
    fun alreadyTold(told: List<Told>, merchant: String, amount: Double?): Boolean = told.any {
        if (amount == null) sameStore(it.merchant, merchant)
        else Math.abs(it.amount - amount) < 0.005 || (sameStore(it.merchant, merchant) && amount <= it.amount * 1.35)
    }
}
