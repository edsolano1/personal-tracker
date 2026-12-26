package com.edsolano.tracker.wallet

import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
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
 * away until the next morning.
 *
 * On the lock screen (his ask, 2026-12-26) it's only the wallet number, whatever the phone's own setting says: the
 * full one is always hidden there, and the short one takes its place while the phone is locked. If that swap is ever
 * missed, the lock screen shows nothing, never his accounts.
 */
object Balances {
    const val CHANNEL = "balances"
    private const val LOCK_CHANNEL = "lock-wallet"
    private const val ID = 9000
    private const val MORNING = 6L      // a new day starts here
    private const val MOST = 8          // lines that fit before Android cuts it off

    private fun prefs(c: Context) = c.getSharedPreferences("balances", Context.MODE_PRIVATE)

    fun on(c: Context) = prefs(c).getBoolean("on", true)
    fun setOn(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("on", on).remove("gone").apply()
        show(c)
    }

    fun onLock(c: Context) = prefs(c).getBoolean("lock", true)
    fun setOnLock(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("lock", on).remove("goneLock").apply()
        show(c)
    }

    enum class Which { NONE, FULL, LOCK }

    /** Which one belongs up right now. Swiping one away doesn't take the other with it. */
    fun which(on: Boolean, onLock: Boolean, locked: Boolean, gone: String?, goneLock: String?, today: String): Which = when {
        onLock && locked && goneLock != today -> Which.LOCK
        on && gone != today -> Which.FULL
        else -> Which.NONE
    }

    private fun locked(c: Context) =
        !c.getSystemService(PowerManager::class.java).isInteractive || c.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /** Lives as long as the app does. Android keeps it running to read the bank pop-ups. */
    private val lockWatch = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = show(
            context,
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> true
                Intent.ACTION_USER_PRESENT -> false
                else -> locked(context)
            },
        )
    }

    fun start(c: Context) {
        ContextCompat.registerReceiver(
            c, lockWatch,
            IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        // Its own channel, without a sound: the phone can be set to keep silent ones off the lock screen.
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(LOCK_CHANNEL, "Wallet on the lock screen", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Only the wallet number"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            },
        )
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

    fun swiped(c: Context, lock: Boolean) = prefs(c).edit().putString(if (lock) "goneLock" else "gone", day().toString()).apply()

    private var shown = ""

    @Synchronized
    fun show(c: Context, locked: Boolean = locked(c)) {
        runCatching {
            val m = NotificationManagerCompat.from(c)
            val a = read(prefs(c).getString("page", null))
            val p = prefs(c)
            val which = which(on(c), onLock(c), locked, p.getString("gone", null), p.getString("goneLock", null), day().toString())
            if (which == Which.NONE || a == null) {
                m.cancel(ID)
                shown = ""
                return
            }
            if (!m.areNotificationsEnabled()) return
            val now = BankAlerts.now(c)
            val left = now.left
            val old = WidgetText.old(WalletNow(left, null, a.at))
            val up = c.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == ID }
            val key = if (which == Which.LOCK) "lock|$left|$old" else "$left|$a|$old"
            if (up && key == shown) return
            m.notify(ID, if (which == Which.LOCK) lock(c, left, old) else build(c, a, left, old))
            shown = key
        }
    }

    private fun swipe(c: Context, code: Int, lock: Boolean) = PendingIntent.getBroadcast(
        c, code, Intent(c, BalancesSwiped::class.java).putExtra("lock", lock), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun lock(c: Context, left: Double?, old: String) = NotificationCompat.Builder(c, LOCK_CHANNEL)
        .setSmallIcon(Occasion.BALANCE.icon)
        .setColor(Occasion.BALANCE.color)
        .setContentTitle("Wallet ${WidgetText.money(left)}")
        .setSubText(old.ifEmpty { null })
        .setContentIntent(
            PendingIntent.getActivity(
                c, 9003, Intent(c, MainActivity::class.java).putExtra("go", "home"),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .setDeleteIntent(swipe(c, 9004, true))
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setCategory(NotificationCompat.CATEGORY_STATUS)
        .setOnlyAlertOnce(true)
        .setShowWhen(false)
        .setLocalOnly(true)
        .build()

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
        .setDeleteIntent(swipe(c, 9002, false))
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
    override fun onReceive(context: Context, intent: Intent) = Balances.swiped(context, intent.getBooleanExtra("lock", false))
}
