package com.edsolano.tracker.wear

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.edsolano.tracker.widget.WatchNote
import com.edsolano.tracker.widget.WidgetText

private const val INK = 0xFFFFFFFF.toInt()
private const val SOFT = 0xFFB4BFB8.toInt()
internal const val PLUS = 0xFF7BDCA6.toInt()
internal const val MINUS = 0xFFFF9C92.toInt()

/** What a tap on the number opens: the wallet, groceries and gas, and the last five purchases under it. */
class WalletScreen : Activity() {
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, k ->
        if (k == "note" || k == "answered") runOnUiThread { heard() }
    }
    private val main = Handler(Looper.getMainLooper())

    /** The question it's waiting on, or 0. */
    private var asking = 0L
    private var away = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        draw()
        if (Alerts.shouldAsk(this)) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        Alerts.tellPhone(this)
    }

    /** Every time he opens it or turns the screen back on, it asks the phone for the newest numbers. */
    override fun onStart() {
        super.onStart()
        Store.prefs(this).registerOnSharedPreferenceChangeListener(changed)
        Alerts.tellPhone(this)
        asking = System.currentTimeMillis()
        away = false
        draw()
        Store.pull(this) {}
        Ask.phone(this, asking, looking = true) { sent -> if (!sent) runOnUiThread { done(true) } }
        main.postDelayed({ done(false) }, 35_000)
    }

    override fun onStop() {
        Store.prefs(this).unregisterOnSharedPreferenceChangeListener(changed)
        main.removeCallbacksAndMessages(null)
        super.onStop()
    }

    private fun heard() {
        if (asking != 0L && Store.answered(this) == asking) done(false) else draw()
    }

    private fun done(phoneAway: Boolean) {
        if (asking == 0L || isDestroyed) return
        asking = 0L
        away = phoneAway
        draw()
    }

    private var scroll: ScrollView? = null
    private var was: Double? = null

    private fun draw() {
        val at = scroll?.scrollY ?: 0
        val note = Store.read(this)
        val face = WalletFace(this, note, if (asking != 0L) Asking.YES else if (away) Asking.AWAY else Asking.NO, was)
        was = note?.now?.left
        setContentView(face)
        // The bezel turns whatever has the focus.
        scroll = face.scroll.apply { requestFocus(); post { scrollTo(0, at) } }
    }
}

enum class Asking { NO, YES, AWAY }

/**
 * The screen itself: a ring that stays put at the edge, and everything else scrolling inside it. A light goes around the
 * ring while it's asking the phone. [was] is the number it showed before, so a change counts there instead of jumping.
 */
class WalletFace(c: Context, note: WatchNote?, asking: Asking = Asking.NO, was: Double? = null) : FrameLayout(c) {
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun text(s: String, size: Float, color: Int, weight: Int = 400) = TextView(context).apply {
        text = s; textSize = size; setTextColor(color); typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        includeFontPadding = false; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; fontFeatureSettings = "tnum"
    }

    private fun LinearLayout.put(v: View, top: Int, width: Int = WRAP_CONTENT) =
        addView(v, LinearLayout.LayoutParams(width, WRAP_CONTENT).apply { topMargin = dp(top); gravity = Gravity.CENTER_HORIZONTAL })

    val scroll = ScrollView(c).apply {
        isVerticalScrollBarEnabled = false
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
    }

    private val col = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(30), dp(29), dp(30), dp(62))
    }

    /** A short bar at the bottom until he scrolls: there's more under it. */
    private val more = View(c).apply {
        background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(2).toFloat(); setColor(0xFF6F7D75.toInt()) }
    }

    /** Near the top and bottom the circle is narrower, so what's there shrinks to fit inside the ring and fades out. */
    private fun bend() {
        val r = width / 2f - dp(16)
        more.visibility = if (scroll.scrollY == 0 && col.height > height) VISIBLE else GONE
        for (i in 0 until col.childCount) {
            val v = col.getChildAt(i)
            val far = kotlin.math.abs(v.top + v.height / 2f - scroll.scrollY - height / 2f) + v.height / 2f
            val room = if (far >= r) 0f else kotlin.math.sqrt(r * r - far * far)
            val s = (room / (v.width / 2f)).coerceIn(.3f, 1f)
            v.scaleX = s
            v.scaleY = s
            v.alpha = ((s - .35f) / .4f).coerceIn(0f, 1f)
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        bend()
    }

    init {
        val now = note?.now
        val left = now?.left
        col.put(text("Wallet", 14f, SOFT, 500), 0)
        val ink = if ((left ?: 0.0) <= -0.5) MINUS else INK
        val big = text(WidgetText.money(left), 44f, ink, 800).apply { letterSpacing = -.02f }
        col.put(big, 4)
        if (was != null && left != null && WidgetText.money(was) != WidgetText.money(left)) {
            big.setTextColor(if (left < was) MINUS else PLUS)
            ValueAnimator.ofFloat(0f, 1f).setDuration(900).apply {
                addUpdateListener { big.text = WidgetText.money(was + (left - was) * it.animatedFraction) }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: Animator) { big.text = WidgetText.money(left); big.postDelayed({ big.setTextColor(ink) }, 400) }
                })
            }.start()
        }
        val under = when {
            asking == Asking.YES -> "Checking…"
            asking == Asking.AWAY -> "Phone not connected"
            now == null -> "Open it on your phone"
            else -> WidgetText.old(now).ifEmpty { WidgetText.payday(now) }
        }
        if (under.isNotEmpty()) col.put(text(under, 13f, SOFT), 5)
        if (!note?.needs.isNullOrEmpty()) col.put(LinearLayout(c).apply {
            note!!.needs.take(2).forEachIndexed { i, n ->
                addView(
                    LinearLayout(c).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        addView(text(WidgetText.money(n.left), 18f, if (n.left <= -0.5) MINUS else INK, 700), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
                        addView(text(n.name, 12.5f, SOFT), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(3) })
                    },
                    LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { if (i > 0) marginStart = dp(24) },
                )
            }
        }, 12)
        val told = WidgetText.updated(note?.last ?: now?.at)
        if (told.isNotEmpty() && !now?.recent.isNullOrEmpty()) col.put(text(told, 12f, SOFT), 14)
        now?.recent.orEmpty().forEachIndexed { i, r ->
            col.put(LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    LinearLayout(c).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(text(r.name, 14.5f, INK, 500))
                        addView(text(WidgetText.day(r.day), 12f, SOFT), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(2) })
                    },
                    LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(8) },
                )
                addView(text(WidgetText.signed(r.amount), 14.5f, if (r.amount > 0) PLUS else MINUS, 600))
            }, if (i == 0) 8 else 12, MATCH_PARENT)
        }
        scroll.addView(col)
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> bend() }
        addView(scroll, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        addView(more, LayoutParams(dp(22), dp(4), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(15) })
        addView(Ring(c, note?.fill ?: 0f, (left ?: 0.0) <= -0.5, asking == Asking.YES), LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }
}

/** How much of this paycheck's money is left, around the edge from the top. All red once it's over. */
private class Ring(c: Context, val fill: Float, val over: Boolean, val asking: Boolean) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }

    private val began = SystemClock.uptimeMillis()

    override fun onDraw(k: Canvas) {
        val d = resources.displayMetrics.density
        p.strokeWidth = 7 * d
        val in_ = 6 * d
        p.color = if (over) MINUS else 0xFF24322A.toInt()
        k.drawArc(in_, in_, width - in_, height - in_, 0f, 360f, false, p)
        if (!over && fill > 0f) {
            p.color = PLUS
            k.drawArc(in_, in_, width - in_, height - in_, -90f, 360f * fill, false, p)
        }
        if (!asking) return
        p.color = 0xE6FFFFFF.toInt()
        k.drawArc(in_, in_, width - in_, height - in_, -90f + (SystemClock.uptimeMillis() - began) % 1400 * 360f / 1400, 22f, false, p)
        postInvalidateOnAnimation()
    }
}
