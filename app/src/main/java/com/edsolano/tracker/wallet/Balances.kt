package com.edsolano.tracker.wallet

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.edsolano.tracker.MainActivity
import com.edsolano.tracker.R
import com.edsolano.tracker.widget.WalletNow
import com.edsolano.tracker.widget.WidgetText
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/** One line of the opened notification. [amount] is minus for money owed. */
data class Line(val name: String, val amount: Double)

/** What the wallet page said is in every account. [total] is the money in his bank accounts; cards and investments aren't in it. */
data class Accounts(val cash: List<Line>, val cards: List<Line>, val invest: List<Line>, val at: Instant?) {
    val total get() = cash.sumOf { it.amount }
}

/**
 * The balances in the notification panel (his ask, 2026-12-26): the wallet number and everything in his bank accounts,
 * and each account once it's opened up. One quiet notification that keeps itself current. Swiped away, it stays
 * away until the next morning. It never shows on the lock screen, since the wallet itself is behind his fingerprint.
 */
object Balances {
    const val CHANNEL = "balances"
    private const val ID = 9000
    private const val MORNING = 6L      // a new day starts here
    private const val MOST = 8          // lines that fit before Android cuts it off

    private fun prefs(c: Context) = c.getSharedPreferences("balances", Context.MODE_PRIVATE)

    fun on(c: Context) = prefs(c).getBoolean("on", true)
    fun setOn(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("on", on).remove("gone").apply()
        show(c)
    }

    fun start(c: Context) {
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Balances", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Your wallet and what's in each account"
                setShowBadge(false)
            },
        )
        show(c)
    }

    /** From the page, each time it loads. */
    fun page(c: Context, json: String) {
        if (read(json) == null) return
        prefs(c).edit().putString("page", json).apply()
        show(c)
    }

    /** Null when it isn't what the page sends, so a bad one never replaces a good one. */
    fun read(json: String?): Accounts? = runCatching {
        val o = JSONObject(json!!)
        fun list(k: String, sign: Int): List<Line> {
            val a = o.optJSONArray(k) ?: JSONArray()
            return List(a.length()) { i -> a.getJSONObject(i).run { Line(getString("n"), sign * getDouble("a")) } }
        }
        Accounts(
            list("cash", 1), list("cards", -1), list("invest", 1),
            runCatching { OffsetDateTime.parse(o.getString("at")).toInstant() }.getOrNull(),
        ).takeIf { it.cash.isNotEmpty() }
    }.getOrNull()

    /** The opened list: bank accounts, then cards, then investments as one. Too many of a kind go together on one line. */
    fun lines(a: Accounts): List<Line> {
        fun fit(l: List<Line>, most: Int, rest: String) =
            if (l.size <= most) l else l.take(most - 1) + Line(rest, l.drop(most - 1).sumOf { it.amount })
        val invest = if (a.invest.isEmpty()) emptyList() else listOf(Line("Investments", a.invest.sumOf { it.amount }))
        val room = MOST - invest.size
        val cards = fit(a.cards, maxOf(1, minOf(a.cards.size, maxOf(room - a.cash.size, 3))), "Other cards")
        return fit(a.cash, room - cards.size, "Other accounts") + cards + invest
    }

    /** Which morning it is: before 6 it's still yesterday's. */
    fun day(clock: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): LocalDate = clock.atZone(zone).minusHours(MORNING).toLocalDate()

    fun swiped(c: Context) = prefs(c).edit().putString("gone", day().toString()).apply()

    private var shown = ""

    @Synchronized
    fun show(c: Context) {
        runCatching {
            val m = NotificationManagerCompat.from(c)
            val a = read(prefs(c).getString("page", null))
            if (!on(c) || a == null) {
                m.cancel(ID)
                shown = ""
                return
            }
            if (prefs(c).getString("gone", null) == day().toString() || !m.areNotificationsEnabled()) return
            val now = BankAlerts.now(c)
            val left = now.left
            val old = WidgetText.old(WalletNow(left, null, a.at))
            val up = c.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == ID }
            val key = "$left|$a|$old"
            if (up && key == shown) return
            m.notify(ID, build(c, a, left, old))
            shown = key
        }
    }

    private fun build(c: Context, a: Accounts, left: Double?, old: String) = NotificationCompat.Builder(c, CHANNEL)
        .setSmallIcon(Occasion.BALANCE.icon)
        .setColor(Occasion.BALANCE.color)
        // The words for anything that can't draw the two numbers.
        .setContentTitle("Wallet ${WidgetText.money(left)}")
        .setContentText("In accounts ${WidgetText.money(a.total)}")
        .setSubText(old.ifEmpty { null })
        .setStyle(NotificationCompat.DecoratedCustomViewStyle())
        .setCustomContentView(RemoteViews(c.packageName, R.layout.note_top).also { top(c, it, a, left) })
        .setCustomBigContentView(
            RemoteViews(c.packageName, R.layout.note_big).also { v ->
                top(c, v, a, left)
                v.removeAllViews(R.id.n_list)
                lines(a).forEach { l ->
                    v.addView(R.id.n_list, RemoteViews(c.packageName, R.layout.note_row).apply {
                        setTextViewText(R.id.n_name, l.name)
                        setTextViewText(R.id.n_amount, WidgetText.money(l.amount))
                        if (l.amount <= -0.5) setColorStateList(R.id.n_amount, "setTextColor", R.color.note_minus)
                    })
                }
            },
        )
        .setContentIntent(
            PendingIntent.getActivity(
                c, 9001, Intent(c, MainActivity::class.java).putExtra("go", "accounts"),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .setDeleteIntent(PendingIntent.getBroadcast(c, 9002, Intent(c, BalancesSwiped::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setVisibility(NotificationCompat.VISIBILITY_SECRET)
        .setCategory(NotificationCompat.CATEGORY_STATUS)
        .setOnlyAlertOnce(true)
        .setShowWhen(false)
        .setLocalOnly(true)   // not on the watch
        .build()

    private fun top(c: Context, v: RemoteViews, a: Accounts, left: Double?) {
        v.setTextViewText(R.id.n_wallet, WidgetText.money(left))
        v.setTextViewText(R.id.n_total, WidgetText.money(a.total))
        if ((left ?: 0.0) <= -0.5) v.setColorStateList(R.id.n_wallet, "setTextColor", R.color.note_minus)
        if (a.total <= -0.5) v.setColorStateList(R.id.n_total, "setTextColor", R.color.note_minus)
        v.setContentDescription(R.id.n_top, "Wallet ${WidgetText.money(left)}, in accounts ${WidgetText.money(a.total)}")
    }
}

/** He swiped it away, so it waits for the next morning. */
class BalancesSwiped : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Balances.swiped(context)
}
