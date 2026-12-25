package com.edsolano.tracker.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import com.edsolano.tracker.MainActivity
import com.edsolano.tracker.R
import com.edsolano.tracker.wallet.BankAlerts
import java.time.LocalDate
import kotlin.math.min

/**
 * The home screen widget (his ask, 2026-12-25): what's left in his wallet. The number is the one on the
 * wallet page, less any purchase his bank already popped up about that the page doesn't show yet, so it
 * drops the moment he spends. The wallet rolls along the track from one payday to the next.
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
        fun refresh(c: Context) {
            runCatching {
                val ids = ids(c)
                if (ids.isEmpty()) return
                val now = BankAlerts.now(c)
                val key = "${WidgetText.money(now.left)}|${WidgetText.label(now)}|${WidgetText.days(now)}|${ids.joinToString()}"
                if (key == shown) return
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
                .ifEmpty { listOf(SizeF(160f, 84f), SizeF(160f, 170f)) }
            m.updateAppWidget(id, RemoteViews(sizes.associateWith { views(c, it, now) }))
        }

        internal fun views(c: Context, s: SizeF, now: WalletNow): RemoteViews {
            val tall = WidgetArt.tall(s.height)
            val v = RemoteViews(c.packageName, if (tall) R.layout.widget_tall else R.layout.widget_short)
            val number = WidgetText.money(now.left)
            val over = (now.left ?: 0.0) <= -0.5
            val days = WidgetText.days(now)
            val label = WidgetText.label(now).let { if (s.width < 130f) it.replace("Left until", "Until") else it }
            v.setImageViewBitmap(R.id.w_scene, scene(c, s, now))
            v.setTextViewText(R.id.w_number, number)
            v.setTextViewText(R.id.w_label, label)
            v.setTextColor(R.id.w_number, if (over) 0xFFA3170F.toInt() else 0xFF15201A.toInt())
            v.setTextColor(R.id.w_label, if (over) 0xFF5B2019.toInt() else 0xFF33423A.toInt())
            if (tall) {
                v.setTextViewText(R.id.w_days, days)
                v.setTextColor(R.id.w_days, if (over) 0xFF5B2019.toInt() else 0xFF33423A.toInt())
                v.setViewVisibility(R.id.w_days, if (days.isEmpty()) View.GONE else View.VISIBLE)
            } else {
                val art = WidgetArt.hasWallet(s.width, s.height)
                val d = c.resources.displayMetrics.density
                v.setViewPadding(R.id.w_box, ((if (art) 16 else 14) * d).toInt(), (9 * d).toInt(), 0, ((if (art) 20 else 7) * d).toInt())
                // Keeps the number clear of the wallet parked on the right.
                val room = if (WidgetArt.wide(s.width)) s.width - 148 else if (art) 62f else 14f
                v.setViewLayoutMargin(R.id.w_number, RemoteViews.MARGIN_END, room, android.util.TypedValue.COMPLEX_UNIT_DIP)
            }
            v.setContentDescription(android.R.id.background, listOf(number, label, days).filter { it.isNotEmpty() }.joinToString(", "))
            v.setOnClickPendingIntent(
                android.R.id.background,
                PendingIntent.getActivity(
                    c, 8000, Intent(c, MainActivity::class.java).putExtra("go", "home"),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            return v
        }

        private fun scene(c: Context, s: SizeF, now: WalletNow): Bitmap {
            // Sharp on his phone, but never so big that Android drops the update.
            val k = min(c.resources.displayMetrics.density, 1100f / s.width)
            val b = Bitmap.createBitmap((s.width * k).toInt().coerceAtLeast(1), (s.height * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(b)
            canvas.scale(k, k)
            WidgetArt.draw(canvas, s.width, s.height, now.left ?: 0.0, WidgetText.along(now, LocalDate.now()))
            return b
        }
    }
}
