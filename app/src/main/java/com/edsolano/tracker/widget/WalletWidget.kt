package com.edsolano.tracker.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import com.edsolano.tracker.MainActivity
import com.edsolano.tracker.R
import com.edsolano.tracker.wallet.BankAlerts

/**
 * The home screen widget (his ask, 2026-12-25): just the number, what's left in his wallet. A tap opens it up
 * to his last five purchases (WidgetSheet), and so does making it tall. The number is the one on the wallet
 * page, less any purchase his bank already popped up about that the page doesn't show yet.
 */
class WalletWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val now = BankAlerts.now(context)
        ids.forEach { draw(context, manager, it, now) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        draw(context, manager, id, BankAlerts.now(context))

    companion object {
        private fun name(c: Context) = ComponentName(c, WalletWidget::class.java)
        private fun ids(c: Context): IntArray = AppWidgetManager.getInstance(c).getAppWidgetIds(name(c))

        fun placed(c: Context): Boolean = runCatching { ids(c).isNotEmpty() }.getOrDefault(false)

        /** Android's own "Add to home screen" window. */
        fun offer(c: Context): Boolean = runCatching {
            val m = AppWidgetManager.getInstance(c)
            m.isRequestPinAppWidgetSupported && m.requestPinAppWidget(name(c), null, null)
        }.getOrDefault(false)

        /** The first time he opens the app without one on his home screen, and never again. */
        fun offerOnce(c: Context) {
            val p = c.getSharedPreferences("widget", Context.MODE_PRIVATE)
            if (p.getBoolean("offered", false) || placed(c)) return
            if (offer(c)) p.edit().putBoolean("offered", true).apply()
        }

        private var shown = ""

        /** The page reports every few seconds, so the widget is only drawn again when what it shows changed. */
        @Synchronized
        fun refresh(c: Context, force: Boolean = false) {
            runCatching {
                val ids = ids(c)
                if (ids.isEmpty()) return
                val now = BankAlerts.now(c)
                val key = "${WidgetText.money(now.left)}|${WidgetText.old(now)}|${now.recent}|${WidgetLook.of(c).light}|${ids.joinToString()}"
                if (key == shown && !force) return
                val m = AppWidgetManager.getInstance(c)
                ids.forEach { draw(c, m, it, now) }
                shown = key
            }
        }

        private fun draw(c: Context, m: AppWidgetManager, id: Int, now: WalletNow) {
            val o = m.getAppWidgetOptions(id)
            @Suppress("DEPRECATION")
            val sizes = (if (Build.VERSION.SDK_INT >= 33) o.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            else o.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES))
                ?.filter { it.width > 40 && it.height > 30 }?.distinct()?.take(6).orEmpty()
                .ifEmpty { listOf(SizeF(110f, 40f), SizeF(180f, 280f)) }
            m.updateAppWidget(id, RemoteViews(sizes.associateWith { views(c, it, now) }))
        }

        internal fun views(c: Context, s: SizeF, now: WalletNow): RemoteViews {
            val look = WidgetLook.of(c)
            val d = c.resources.displayMetrics.density
            val v = RemoteViews(c.packageName, R.layout.widget_number)
            val number = WidgetText.money(now.left)
            val old = if (s.height >= 56) WidgetText.old(now) else ""
            v.setInt(android.R.id.background, "setBackgroundResource", look.glass)
            v.setTextViewText(R.id.w_number, number)
            v.setTextColor(R.id.w_number, if ((now.left ?: 0.0) <= -0.5) look.minus else look.ink)
            v.setTextViewText(R.id.w_old, old)
            v.setTextColor(R.id.w_old, look.muted)
            v.setViewVisibility(R.id.w_old, if (old.isEmpty()) View.GONE else View.VISIBLE)

            val list = if (s.width < 150) emptyList() else now.recent.take(WidgetText.rows(s.height))
            // A big card with only the number keeps it and its small line together in the middle.
            val side = ((if (s.width < 110) 10 else 18) * d).toInt()
            val ends = (if (list.isEmpty()) maxOf(6f, (s.height - 84) / 2) else 6f).times(d).toInt()
            v.setViewPadding(android.R.id.background, side, ends, side, ends)
            v.removeAllViews(R.id.w_list)
            v.setViewVisibility(R.id.w_list, if (list.isEmpty()) View.GONE else View.VISIBLE)
            list.forEach { r ->
                v.addView(R.id.w_list, RemoteViews(c.packageName, R.layout.widget_row).apply {
                    setImageViewBitmap(R.id.r_pic, WidgetPics.tile(c, r.name))
                    setTextViewText(R.id.r_name, r.name)
                    setTextColor(R.id.r_name, look.ink)
                    setTextViewText(R.id.r_amount, WidgetText.signed(r.amount))
                    setTextColor(R.id.r_amount, if (r.amount > 0) look.plus else look.minus)
                })
            }
            if (list.isEmpty()) v.setContentDescription(android.R.id.background, listOf(number, "left until payday", old).filter { it.isNotEmpty() }.joinToString(", "))
            // The list already showing: a tap goes to the wallet. Just the number: a tap opens it up right there.
            // That one stays changeable so the home screen can say where the widget sits.
            v.setOnClickPendingIntent(
                android.R.id.background,
                if (list.isNotEmpty()) PendingIntent.getActivity(
                    c, 8000, Intent(c, MainActivity::class.java).putExtra("go", "charges"),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ) else PendingIntent.getActivity(
                    c, 8001, Intent(c, WidgetSheet::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            return v
        }
    }
}
