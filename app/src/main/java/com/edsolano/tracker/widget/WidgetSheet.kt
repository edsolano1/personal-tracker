package com.edsolano.tracker.widget

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.Outline
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ScrollView
import androidx.core.animation.doOnEnd
import com.edsolano.tracker.MainActivity
import com.edsolano.tracker.wallet.BankAlerts
import kotlin.math.max
import kotlin.math.min

/**
 * The widget, opened up: it grows from where the widget sits into the number and his last five purchases,
 * and shrinks back on a tap outside or Back. The wallet itself still asks for his fingerprint.
 */
class WidgetSheet : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var scrim: View
    private lateinit var card: ScrollView
    private var from = Rect()
    private var full = Rect()
    private var at = 0f
    private var moving: ValueAnimator? = null
    private var placed = false

    /** Folding or turning the phone starts this over, and the widget's old spot means nothing any more. */
    private var moved = false

    private val d get() = resources.displayMetrics.density
    private fun dp(n: Int) = (n * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        moved = savedInstanceState != null
        window.setDecorFitsSystemWindows(false)
        window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
        val look = WidgetLook.of(this)
        scrim = View(this).apply { setBackgroundColor(0x80000000.toInt()); alpha = 0f }
        card = ScrollView(this).apply {
            setBackgroundColor(look.card)
            isVerticalScrollBarEnabled = false
            isClickable = true
            addView(SheetCard(this@WidgetSheet, look, BankAlerts.now(this@WidgetSheet), ::open))
            clipToOutline = true
            visibility = View.INVISIBLE
        }
        root = FrameLayout(this).apply {
            addView(scrim, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(card, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            setOnClickListener { close() }
            contentDescription = "Close"
            addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob -> if (r - l != or - ol || b - t != ob - ot) post { place() } }
        }
        setContentView(root)
    }

    /** Lines the card up with the widget, moved only as much as it takes to fit on the screen. */
    private fun place() {
        if (root.width == 0) return
        val bars = root.rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val gap = dp(8)
        val area = Rect((bars?.left ?: 0) + gap, (bars?.top ?: 0) + gap, root.width - (bars?.right ?: 0) - gap, root.height - (bars?.bottom ?: 0) - gap)
        val spot = intent.sourceBounds?.takeIf { it.width() > 0 && it.height() > 0 && Rect.intersects(it, area) && !moved }
        val w = min(max(spot?.width() ?: 0, dp(260)), area.width())
        card.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(area.height(), View.MeasureSpec.AT_MOST))
        val h = card.measuredHeight
        val x = (spot?.left ?: ((root.width - w) / 2)).coerceIn(area.left, area.right - w)
        val y = (spot?.top ?: ((root.height - h) / 2)).coerceIn(area.top, max(area.top, area.bottom - h))
        full = Rect(x, y, x + w, y + h)
        from = spot?.let { Rect(it) } ?: Rect(x, y + h / 3, x + w, y + h * 2 / 3)
        card.layoutParams = FrameLayout.LayoutParams(w, h).apply { leftMargin = x; topMargin = y }
        card.visibility = View.VISIBLE
        if (!placed) { placed = true; run(1f, 260) } else show(at)
    }

    private fun show(f: Float) {
        at = f
        fun mix(a: Int, b: Int) = a + (b - a) * f
        scrim.alpha = f
        val l = mix(from.left, full.left); val t = mix(from.top, full.top)
        val r = mix(from.right, full.right); val b = mix(from.bottom, full.bottom)
        card.translationX = l - full.left
        card.translationY = t - full.top
        val radius = resources.getDimension(android.R.dimen.system_app_widget_background_radius)
        card.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, o: Outline) = o.setRoundRect(0, 0, (r - l).toInt(), (b - t).toInt(), radius)
        }
        card.alpha = min(1f, .4f + f * 2)
    }

    private fun run(to: Float, ms: Long, then: () -> Unit = {}) {
        moving?.cancel()
        moving = ValueAnimator.ofFloat(at, to).apply {
            duration = ms
            interpolator = PathInterpolator(.2f, 0f, 0f, 1f)
            addUpdateListener { show(it.animatedValue as Float) }
            doOnEnd { if (at == to) then() }
            start()
        }
    }

    private var closing = false
    private fun close() {
        if (closing) return
        closing = true
        run(0f, 170) { finish(); quiet() }
    }

    @Suppress("DEPRECATION")
    private fun quiet() = overridePendingTransition(0, 0)

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = close()

    /** Home, another app or the screen turning off closes it, so his purchases aren't left open. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

    private fun open(go: String) {
        startActivity(Intent(this, MainActivity::class.java).putExtra("go", go).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
