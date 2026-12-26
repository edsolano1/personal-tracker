package com.edsolano.tracker.wallet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.edsolano.tracker.MainActivity
import com.edsolano.tracker.widget.Need
import com.edsolano.tracker.widget.Recent
import com.edsolano.tracker.widget.WalletNow
import com.edsolano.tracker.widget.WalletWidget
import com.edsolano.tracker.widget.WatchNote
import com.edsolano.tracker.widget.WidgetPics
import com.edsolano.tracker.widget.WidgetText
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Spending alerts the moment his bank knows (his ask, 2026-12-20). Plaid can be hours behind,
 * but the bank's app pops up on the phone right away. This reads that pop-up, posts one alert
 * with what's left to spend, and clears the bank's. Samsung Wallet's pop-up is read the same way, since
 * Barclays only reports a purchase days later (2026-12-26). Everything stays on the phone.
 */
object BankAlerts {
    const val CHANNEL = "spend"
    private const val DAY = 24 * 60 * 60 * 1000L

    private fun prefs(c: Context) = c.getSharedPreferences("bank-alerts", Context.MODE_PRIVATE)
    private fun component(c: Context) = ComponentName(c, BankListener::class.java)

    fun granted(c: Context): Boolean =
        c.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component(c))

    /** Clearing the bank's pop-up can be turned off; the alerts keep coming either way. */
    fun replaces(c: Context) = prefs(c).getBoolean("replace", true)
    fun setReplaces(c: Context, on: Boolean) = prefs(c).edit().putBoolean("replace", on).apply()

    /** True once, so the setup panel opens by itself the first time and never nags after. */
    fun firstLook(c: Context): Boolean {
        if (prefs(c).getBoolean("offered", false)) return false
        prefs(c).edit().putBoolean("offered", true).apply()
        return true
    }

    /** Bank apps that have sent a pop-up since access was turned on: package to name. */
    fun banks(c: Context): Map<String, String> =
        prefs(c).getStringSet("banks", emptySet()).orEmpty().mapNotNull { p -> BankText.bank(p)?.let { p to it } }.toMap()

    fun lastCaught(c: Context): String? = prefs(c).getString("lastCaught", null)

    /** The last tap to pay it read, and one it couldn't, word for word, so its wording can be added. */
    fun lastTap(c: Context): String? = prefs(c).getString("lastTap", null)
    fun unreadTap(c: Context): String? = prefs(c).getString("unreadTap", null)

    fun start(c: Context) {
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Spending alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Each purchase, as soon as your bank reports it"
            },
        )
        if (granted(c)) runCatching { NotificationListenerService.requestRebind(component(c)) }
    }

    // ---- what the wallet page last showed ----

    @Synchronized
    fun page(c: Context, json: String) {
        runCatching {
            JSONObject(json).getDouble("left")
            prefs(c).edit().putString("page", json).putLong("pageAt", System.currentTimeMillis()).apply()
        }
        WalletWidget.refresh(c)
        Balances.show(c)
        Watch.send(c)
    }

    /** The page's last five, with their pictures, for the widget (his ask, 2026-12-25). */
    fun recent(c: Context, json: String) {
        runCatching {
            val a = JSONArray(json)
            WidgetPics.save(c, a) { WalletWidget.refresh(c, force = true) }
            val out = JSONArray()
            for (i in 0 until minOf(a.length(), WidgetText.ROWS)) a.getJSONObject(i).run {
                out.put(JSONObject().put("m", getString("m")).put("a", getDouble("a")).put("d", getString("d")))
            }
            prefs(c).edit().putString("recent", out.toString()).apply()
        }
        WalletWidget.refresh(c, force = true)
        Watch.send(c)
    }

    /** From the page; before it has sent its own list, the newest charges it told the alerts about. */
    private fun recent(c: Context): List<Recent> = runCatching {
        val a = JSONArray(prefs(c).getString("recent", null)!!)
        List(a.length()) { i -> a.getJSONObject(i).run { Recent(getString("m"), getDouble("a"), getString("d")) } }
    }.getOrElse { charges(c).map { Recent(it.merchant, -it.spent, it.day) } }

    /** How long ago the page was last read, in milliseconds. Below zero is never. */
    fun age(c: Context): Long = prefs(c).getLong("pageAt", 0L).let { if (it == 0L) -1 else System.currentTimeMillis() - it }

    /** The page's own numbers are over an hour old, so it just asked the banks for new ones. */
    fun behind(c: Context): Boolean = runCatching {
        val at = OffsetDateTime.parse(JSONObject(prefs(c).getString("page", null)!!).getString("at")).toInstant().toEpochMilli()
        System.currentTimeMillis() - at > 60 * 60_000L
    }.getOrDefault(false)

    private fun pageLeft(c: Context): Double? =
        runCatching { JSONObject(prefs(c).getString("page", null)!!).getDouble("left") }.getOrNull()

    /**
     * What the home screen widget shows: the page's number less what was bought since. A purchase from before
     * this paycheck, or one the page never matched after two days, doesn't hold the number down.
     */
    fun now(c: Context): WalletNow {
        val o = runCatching { JSONObject(prefs(c).getString("page", null)!!) }.getOrNull() ?: return WalletNow(null, null, null)
        fun day(k: String) = runCatching { LocalDate.parse(o.getString(k)) }.getOrNull()
        val from = day("from")
        val waiting = BankText.waiting(recentlyTold(c, from), charges(c))
        val left = runCatching { BankText.left(o.getDouble("left"), waiting, charges(c), needs(o)) }.getOrNull()
        return WalletNow(
            left, day("payday"), runCatching { OffsetDateTime.parse(o.getString("at")).toInstant() }.getOrNull(),
            WidgetText.recent(waiting.map { Recent(it.merchant, -it.amount, it.day) }, recent(c)),
        )
    }

    /** The same for his watch, with the ring and what's left of groceries and gas. Null until the page has been read. */
    fun watch(c: Context): WatchNote? {
        val o = runCatching { JSONObject(prefs(c).getString("page", null)!!) }.getOrNull() ?: return null
        val now = now(c)
        val left = now.left ?: return null
        val charges = charges(c)
        val waiting = BankText.waiting(recentlyTold(c, runCatching { LocalDate.parse(o.getString("from")) }.getOrNull()), charges)
        val spent = waiting.groupBy { BankText.kind(it.merchant, charges) }.mapValues { (_, l) -> l.sumOf { it.amount } }
        val last = listOfNotNull(now.at, waiting.maxOfOrNull { it.at }?.let(java.time.Instant::ofEpochMilli)).maxOrNull()
        return WatchNote(now, maxOf(o.optDouble("of", left), left), needs(o).map { (name, n) -> Need(name, n - (spent[name] ?: 0.0)) }, last)
    }

    private fun recentlyTold(c: Context, from: LocalDate?) =
        told(c).filter { System.currentTimeMillis() - it.at < (if (BankText.TAP in it.from) 5 else 2) * DAY && (from == null || !LocalDate.parse(it.day).isBefore(from)) }

    /**
     * For the page, which hands over its own numbers: the purchases it hasn't seen yet, so it can count them the moment
     * he opens it: [{id, m, a, d, k}], where k is "Groceries", "Gas" or "" (2026-12-26).
     */
    @Synchronized
    fun waiting(c: Context, json: String): String = runCatching {
        val o = JSONObject(json)
        val charges = charges(o)
        val out = JSONArray()
        BankText.waiting(recentlyTold(c, runCatching { LocalDate.parse(o.getString("from")) }.getOrNull()), charges).forEach { t ->
            out.put(
                JSONObject().put("id", "bank-${t.at}").put("m", t.merchant).put("a", t.amount).put("d", t.day)
                    .put("k", if (t.envelope) BankText.kind(t.merchant, charges).orEmpty() else ""),
            )
        }
        out.toString()
    }.getOrDefault("[]")

    /** What the page says is left of groceries and of gas. Below zero is over. */
    private fun needs(page: JSONObject): Map<String, Double> = runCatching {
        val a = page.getJSONArray("needs")
        List(a.length()) { a.getJSONObject(it) }.associate { it.getString("name") to it.getDouble("left") }
    }.getOrDefault(emptyMap())

    private fun charges(c: Context): List<Charge> =
        runCatching { charges(JSONObject(prefs(c).getString("page", null)!!)) }.getOrDefault(emptyList())

    private fun charges(page: JSONObject): List<Charge> = runCatching {
        val a = page.getJSONArray("charges")
        List(a.length()) { i ->
            a.getJSONObject(i).run {
                Charge(optString("id"), optString("m"), optString("raw"), -getDouble("a"), getString("d"), optString("c"))
            }
        }
    }.getOrDefault(emptyList())

    // ---- purchases already announced (kept 4 days: long enough for Plaid to catch up, 6 for a tap, since Barclays is slower) ----

    private fun told(c: Context): List<Told> = runCatching {
        val a = JSONArray(prefs(c).getString("told", "[]"))
        List(a.length()) { i ->
            a.getJSONObject(i).run {
                val k = getJSONArray("known")
                Told(getString("m"), getDouble("a"), getLong("at"), getString("d"), getBoolean("e"), List(k.length()) { k.getString(it) }.toSet(),
                    optJSONArray("from")?.let { f -> List(f.length()) { f.getString(it) }.toSet() }.orEmpty())
            }
        }
    }.getOrDefault(emptyList()).filter { System.currentTimeMillis() - it.at < (if (BankText.TAP in it.from) 6 else 4) * DAY }

    private fun save(c: Context, list: List<Told>) {
        val a = JSONArray()
        list.takeLast(60).forEach { t ->
            a.put(
                JSONObject().put("m", t.merchant).put("a", t.amount).put("at", t.at).put("d", t.day)
                    .put("e", t.envelope).put("known", JSONArray(t.known.toList())).put("from", JSONArray(t.from.toList())),
            )
        }
        prefs(c).edit().putString("told", a.toString()).apply()
    }

    /** The hourly check asks this so a charge that was already announced doesn't buzz twice. */
    @Synchronized
    fun alreadyTold(c: Context, merchant: String, amount: Double?): Boolean = BankText.alreadyTold(told(c), merchant, amount)

    /**
     * A budget he was already told he broke, by the bank's pop-up. When the wallet finds out hours later it's the same news,
     * unless it's over by more.
     */
    @Synchronized
    fun hitTold(c: Context, name: String, over: Double): Boolean = runCatching {
        val h = JSONObject(prefs(c).getString("hits", "{}")!!).getJSONObject(name)
        // A new paycheck starts its budgets over.
        h.optString("from") == paycheck(c) && System.currentTimeMillis() - h.getLong("at") < 6 * DAY && over < h.getDouble("over") + 1
    }.getOrDefault(false)

    private fun paycheck(c: Context) = runCatching { JSONObject(prefs(c).getString("page", null)!!).optString("from") }.getOrDefault("")

    private fun saveHit(c: Context, name: String, over: Double) {
        val all = runCatching { JSONObject(prefs(c).getString("hits", "{}")!!) }.getOrDefault(JSONObject())
        all.put(name, JSONObject().put("over", over).put("at", System.currentTimeMillis()).put("from", paycheck(c)))
        prefs(c).edit().putString("hits", all.toString()).apply()
    }

    @Synchronized
    fun toldRecently(c: Context): Boolean = told(c).any { System.currentTimeMillis() - it.at < 2 * DAY }

    // ---- a pop-up from a bank app ----

    /** Returns true when the bank's pop-up has been replaced and can be cleared. */
    @Synchronized
    fun handle(c: Context, sbn: StatusBarNotification, bank: String, silenced: Boolean): Boolean {
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val body = (n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: n.extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isBlank() && body.isBlank()) return false

        val p = prefs(c)
        p.edit().putStringSet("banks", p.getStringSet("banks", emptySet()).orEmpty() + sbn.packageName).apply()

        // The same pop-up can be posted again when the bank app updates it.
        val now = System.currentTimeMillis()
        val key = "${sbn.key}|${(title + body).hashCode()}"
        val done = p.getStringSet("done", emptySet()).orEmpty().filter { now - (it.substringAfterLast("@").toLongOrNull() ?: 0L) < DAY }
        if (done.any { it.substringBeforeLast("@") == key && sbn.postTime - it.substringAfterLast("@").toLong() < 60_000 }) return false
        p.edit().putStringSet("done", (done + "$key@${sbn.postTime}").toSet()).apply()
        val id = "$key@${sbn.postTime}".hashCode()

        val tap = bank == BankText.TAP
        val buy = if (tap) BankText.tap(title, body) else BankText.parse(title, body)
        if (buy == null) {
            if (tap && "$" in "$title $body") p.edit().putString("unreadTap", "$title\n$body".trim().take(300)).apply()
            // Not a purchase: the bank's pop-up stays. If its pop-ups are silenced, make sure
            // a fraud question or a declined card still makes noise.
            if (silenced && BankText.urgent("$title $body")) post(c, id, title.ifBlank { bank }, body, bank, n.contentIntent, Occasion.BANK)
            return false
        }

        val charges = charges(c)
        val today = LocalDate.now().toString()
        // Barclays can tell him days after the wallet already did.
        if ((buy.day != null || bank == "Barclays") && (BankText.counted(buy, charges, today) || BankText.alreadyTold(told(c), buy.merchant, buy.amount))) return replaces(c)
        // Read late, after the app was away: the wallet may have it already.
        if (now - sbn.postTime > 10 * 60_000L) {
            val then = java.time.Instant.ofEpochMilli(sbn.postTime).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
            if (BankText.counted(buy.copy(day = buy.day ?: then), charges, today)) return replaces(c)
        }
        // Both of them report a tap with a bank card. It's one purchase.
        val before = told(c)
        BankText.twin(before, buy, bank, now)?.let { t ->
            save(c, before.map { if (it === t) it.copy(from = it.from + bank) else it })
            return replaces(c)
        }
        if (tap && BankText.hold(buy.amount, BankText.kind(buy.merchant, charges))) return false
        val name = BankText.name(buy.merchant, charges)
        val envelope = BankText.envelope(buy.merchant, charges)
        val list = before + Told(name, buy.amount, now, buy.day ?: today, envelope, charges.map { it.id }.toSet(), setOf(bank))

        val waiting = BankText.waiting(list, charges)
        val needs = runCatching { needs(JSONObject(p.getString("page", null)!!)) }.getOrDefault(emptyMap())
        val left = pageLeft(c)?.let { BankText.left(it, waiting, charges, needs) }
        val kind = if (envelope) BankText.kind(buy.merchant, charges) else null
        val need = kind?.let { k -> needs[k]?.minus(waiting.filter { BankText.kind(it.merchant, charges) == k }.sumOf { it.amount }) }
        // This one broke its budget: the alert is about the hit, and tapping it goes to where he takes it.
        val hit = need?.let { BankText.hit(it + buy.amount, buy.amount) }?.takeIf { it >= 1 }
        val price = String.format(Locale.US, "$%,.2f", buy.amount)
        if (kind != null && need != null && hit != null && left != null) {
            val said = "$name $price\nWallet −${dollars(hit)}, ${if (left < 0) "−" else ""}${dollars(left)} left"
            if (!post(c, id, "$kind is ${dollars(-need)} over", said, bank, n.contentIntent, Occasion.HIT, "over:$kind")) return false
            saveHit(c, kind, -need)
            return caught(c, list, "$name · $price", tap)
        }
        val text = when {
            left == null -> "Charged on $bank"
            need != null && need < 0 -> "$kind is ${dollars(-need)} over"
            need != null -> "About ${dollars(need)} left for ${kind.lowercase()}"
            left < 0 && !envelope -> "About ${dollars(-left)} over your spending money"
            envelope -> "From groceries & gas. About ${dollars(maxOf(left, 0.0))} still left to spend"
            else -> "About ${dollars(left)} left to spend"
        }
        val headline = "$name · $price"
        if (!post(c, id, headline, text, bank, n.contentIntent)) return false
        return caught(c, list, headline, tap)
    }

    /** Told: remember it, and take it off the widget and the balances right away. */
    private fun caught(c: Context, list: List<Told>, headline: String, tap: Boolean): Boolean {
        save(c, list)
        prefs(c).edit().putString("lastCaught", headline).apply { if (tap) putString("lastTap", headline).remove("unreadTap") }.apply()
        WalletWidget.refresh(c)
        Balances.show(c)
        Watch.send(c)
        return replaces(c)
    }

    private fun dollars(n: Double) = "$" + String.format(Locale.US, "%,d", abs(n).roundToInt())

    /** A sample, so he can see and hear what an alert is like. */
    fun sample(c: Context): Boolean =
        post(c, 1, "Test store · $12.34", pageLeft(c)?.let { "About ${dollars(maxOf(it, 0.0))} left to spend" } ?: "This is only a test", "Test", null)

    /** False when Android wouldn't show it, so the bank's own pop-up is left in place. */
    private fun post(
        c: Context, id: Int, title: String, text: String, bank: String, bankPage: PendingIntent?,
        what: Occasion = Occasion.OUT, go: String = "charges",
    ): Boolean {
        val m = NotificationManagerCompat.from(c)
        if (!m.areNotificationsEnabled()) return false
        if (m.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val open = PendingIntent.getActivity(
            c, 7000 + (go.hashCode() and 0x1FF), Intent(c, MainActivity::class.java).putExtra("go", go),   // one for each place, so they don't overwrite each other
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(what.icon)
            .setColor(what.color)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSubText(bank)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setLocalOnly(Watch.shows(c, what))
        if (bankPage != null) b.addAction(0, "Open $bank", bankPage)
        return runCatching { m.notify("spend", id, b.build()) }.onFailure { Log.w("BankAlerts", "couldn't post", it) }.isSuccess
            .also { if (it) Watch.alert(c, title, text, what) }
    }
}

/** Android calls this for every pop-up on the phone; anything not from a bank app is dropped on the first line. */
class BankListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val bank = BankText.bank(sbn.packageName) ?: return
        val rank = Ranking()
        val silenced = currentRanking?.getRanking(sbn.key, rank) == true && rank.importance < NotificationManager.IMPORTANCE_DEFAULT
        val replaced = runCatching { BankAlerts.handle(applicationContext, sbn, bank, silenced) }
            .onFailure { Log.w("BankAlerts", "left the bank's pop-up alone", it) }.getOrDefault(false)
        if (replaced) cancelNotification(sbn.key)
    }

    /** Catch up on bank pop-ups from the last few hours that came in while this wasn't running. */
    override fun onListenerConnected() {
        val since = System.currentTimeMillis() - 6 * 60 * 60 * 1000L
        runCatching { activeNotifications }.getOrNull()?.filter { it.postTime > since }?.sortedBy { it.postTime }
            ?.forEach { onNotificationPosted(it) }
    }
}
