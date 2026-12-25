package com.edsolano.tracker.widget

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** What's on the opened widget: the number, the last five purchases, and the way into the wallet. */
@SuppressLint("ViewConstructor")
class SheetCard(context: Context, look: WidgetLook, now: WalletNow, open: (String) -> Unit) : LinearLayout(context) {
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun text(s: String, size: Float, color: Int, weight: Int = 400) = TextView(context).apply {
        text = s; textSize = size; setTextColor(color); typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        includeFontPadding = false; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
    }

    private val asButton = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = "android.widget.Button"
        }
    }

    private fun row(look: WidgetLook, r: Recent, open: (String) -> Unit) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(54)
        setPadding(dp(18), dp(6), dp(18), dp(6))
        background = RippleDrawable(ColorStateList.valueOf(if (look.light) 0x1F15201A else 0x1FFFFFFF), null, GradientDrawable().apply { setColor(Color.WHITE) })
        addView(ImageView(context).apply { setImageBitmap(WidgetPics.tile(context, r.name)) }, LinearLayout.LayoutParams(dp(36), dp(36)))
        addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(r.name, 15f, look.ink, 500))
                addView(text(WidgetText.day(r.day), 12.5f, look.muted), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(3) })
            },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(12); marginEnd = dp(10) },
        )
        addView(text(WidgetText.signed(r.amount), 15f, if (r.amount > 0) look.plus else look.minus, 600).apply { fontFeatureSettings = "tnum" })
        contentDescription = "${r.name}, ${WidgetText.signed(r.amount)}, ${WidgetText.day(r.day)}"
        accessibilityDelegate = asButton
        setOnClickListener { open("charges") }
    }

    init {
        orientation = VERTICAL
        val number = text(WidgetText.money(now.left), 36f, if ((now.left ?: 0.0) <= -0.5) look.minus else look.ink, 800).apply { letterSpacing = -.02f }
        val under = text(listOf(WidgetText.until(now), WidgetText.old(now)).filter { it.isNotEmpty() }.joinToString(", "), 13f, look.muted)
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(8))
            addView(number)
            addView(under, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(4) })
        })
        now.recent.forEach { addView(row(look, it, open)) }
        addView(
            text("Open wallet", 15f, Color.WHITE, 600).apply {
                gravity = Gravity.CENTER
                minHeight = dp(48)
                background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0xFF1F6E48.toInt()) }, null)
                accessibilityDelegate = asButton
                setOnClickListener { open("home") }
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(14), dp(10), dp(14), dp(14)) },
        )
    }
}
