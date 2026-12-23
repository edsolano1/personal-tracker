package com.edsolano.tracker.chat

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Message
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The in-app chat (his ask, 2026-11-20: "I don't want to leave the app to ask questions").
 * A panel slides up over the app with his Claude Code chats, each in its own tab, shown
 * through Remote Control's own page on claude.ai. Nothing is relayed: it is the real chat.
 *
 * Each tab remembers the last claude.ai page it was on, so the first time he picks the
 * chat from the list and after that the tab opens straight to it. The pages stay loaded
 * while the panel is closed, so reopening is instant and a half-typed message survives.
 */
class ChatPanel(private val activity: Activity) {
    private companion object {
        const val HOME = "https://claude.ai/code"
        val TABS = listOf("money" to "App & money", "shopping" to "Shopping")
        // The chat each tab opens, found by its title in the claude.ai/code list (his ask, Nov 29:
        // the button should go straight to this chat or the Shopping one, not the Claude home screen).
        // The app can't learn a chat's link any other way; once it opens one, the tab remembers it.
        val CHAT = mapOf("money" to "personal-tracker", "shopping" to "shopping")
        // Their links, read off the claude.ai/code list on Nov 29. Used first; the title search
        // above is the fallback if a chat is ever replaced.
        val LINK = mapOf("money" to "https://claude.ai/code/session_0191yEU76TXXDrvCFctfdp9j",
                         "shopping" to "https://claude.ai/code/session_0191yEU7wXn8cAeyw6mBmv7G")
        const val LINKS_SET = 2  // bump to drop chats the tabs remembered before LINK changed
        // Sign-in and the chat itself stay inside; any other link (a store, an article) opens outside.
        val INSIDE = listOf("claude.ai", "claude.com", "anthropic.com", "google.com", "gstatic.com", "googleusercontent.com", "apple.com")
        // claude.ai pages that are part of signing in. Before 0.13.1 the tab remembered these
        // too, so it kept reopening a used-up sign-in link and landed on the login screen (Nov 29).
        val AUTH = listOf("/login", "/logout", "/magic-link", "/oauth", "/auth", "/api/auth", "/onboarding")
        const val BG = 0xFF0E1411.toInt()
        const val SURFACE = 0xFF161F1A.toInt()
        const val FG = 0xFFE5EDE8.toInt()
        const val MUTED = 0xFF90A097.toInt()
        const val CLAUDE = 0xFFD97757.toInt()
    }

    private val prefs = activity.getSharedPreferences("chat-panel", Context.MODE_PRIVATE)
    private val webs = LinkedHashMap<String, WebView>()
    private val tabs = mutableMapOf<String, TextView>()
    private var current = prefs.getString("tab", TABS[0].first) ?: TABS[0].first
    private val host = FrameLayout(activity)
    private val dialog: Dialog by lazy { build() }
    private val picked = mutableSetOf<String>()  // tabs that already jumped to their chat this run

    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()

    /** Sign-in pages and one-time sign-in links: never remembered as the tab's chat. */
    private fun isAuth(url: String?): Boolean {
        val u = Uri.parse(url ?: return false)
        val p = u.path.orEmpty()
        return u.host != "claude.ai" || AUTH.any { p == it || p.startsWith("$it/") || p.startsWith("$it?") }
    }

    private fun startUrl(key: String): String {
        if (prefs.getInt("links-set", 0) < LINKS_SET) {
            // Before 0.13.2 a tab could have remembered the home list or the wrong chat; start clean.
            prefs.edit().apply { TABS.forEach { remove("url-${it.first}") } }.putInt("links-set", LINKS_SET).apply()
        }
        return prefs.getString("url-$key", null)?.takeIf { "/code/session_" in it && !isAuth(it) }
            ?: LINK[key] ?: HOME
    }

    fun open(tab: String?) {
        // A tab left on Google's sign-in hand-off page is stuck; start it over from its chat.
        webs.forEach { (k, w) ->
            if (w.url?.startsWith("https://accounts.google.com/gsi/") == true) w.loadUrl(startUrl(k))
        }
        select(TABS.firstOrNull { it.first == tab }?.first ?: current)
        dialog.show()
    }

    private var covered = false

    /** The app locked: the panel is its own window, so it has to go away or it would sit over the lock. */
    fun cover() { if (webs.isNotEmpty() && dialog.isShowing) { covered = true; dialog.dismiss() } }

    /** Unlocked: back to the chat he was in, with anything half-typed still there. */
    fun uncover() { if (covered) { covered = false; dialog.show() } }

    private fun build(): Dialog {
        val root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG) }
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(BG)
        }
        TABS.forEach { (key, label) ->
            val t = TextView(activity).apply {
                text = label
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener { select(key) }
            }
            tabs[key] = t
            bar.addView(t, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        }
        bar.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(TextView(activity).apply {
            text = "Done"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(CLAUDE)
            setPadding(dp(12), dp(8), dp(4), dp(8))
            setOnClickListener { CookieManager.getInstance().flush(); dialog.hide() }
        })
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(host, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        // Room for the status bar on top, and for the navigation bar or keyboard at the bottom.
        root.setOnApplyWindowInsetsListener { v, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            v.setPadding(0, b.top, 0, b.bottom)
            WindowInsets.CONSUMED
        }

        return Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar).apply {
            setContentView(root)
            window?.apply {
                setBackgroundDrawable(ColorDrawable(BG))
                setWindowAnimations(android.R.style.Animation_InputMethod)  // slides up from the bottom
                setDecorFitsSystemWindows(false)
            }
            // Back goes back inside the chat first, then closes the panel (the chats stay loaded).
            setOnKeyListener { _, code, ev ->
                if (code != KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
                if (ev.action == KeyEvent.ACTION_UP) {
                    val w = webs[current]
                    if (w != null && w.canGoBack()) w.goBack() else hide()
                }
                true
            }
        }
    }

    private fun select(key: String) {
        current = key
        prefs.edit().putString("tab", key).apply()
        val w = web(key)
        webs.forEach { (k, v) -> v.visibility = if (k == key) View.VISIBLE else View.GONE }
        if (w.parent == null) host.addView(w, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        tabs.forEach { (k, t) ->
            val on = k == key
            t.setTextColor(if (on) FG else MUTED)
            t.background = GradientDrawable().apply {
                cornerRadius = dp(99).toFloat()
                setColor(if (on) SURFACE else Color.TRANSPARENT)
                if (on) setStroke(dp(1), CLAUDE)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun web(key: String): WebView = webs.getOrPut(key) {
        WebView(activity).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // claude.ai and Google sign-in refuse embedded browsers that say so; look like Chrome.
            settings.userAgentString = settings.userAgentString.replace("; wv)", ")")
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            // Google sign-in finishes in a popup window. Without one it loads in place and the
            // page goes blank (2026-11-20), so give it a real popup over the panel.
            settings.setSupportMultipleWindows(true)
            settings.javaScriptCanOpenWindowsAutomatically = true
            webChromeClient = Popups()
            setBackgroundColor(BG)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                    val u = req.url
                    val h = u.host ?: return false
                    if (u.scheme == "https" && INSIDE.any { h == it || h.endsWith(".$it") }) return false
                    runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    return true
                }

                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                    if (url.startsWith("https://claude.ai/code/session_") && !isAuth(url)) {
                        prefs.edit().putString("url-$key", url).apply()
                        picked += key
                    }
                }

                override fun onPageFinished(view: WebView, url: String) {
                    // Write the sign-in cookie to disk now, so it survives the app being closed.
                    CookieManager.getInstance().flush()
                    if (key !in picked && Uri.parse(url).let { it.host == "claude.ai" && it.path.orEmpty().trimEnd('/') == "/code" }) {
                        picked += key
                        view.evaluateJavascript(pickScript(CHAT[key] ?: return), null)
                    }
                }
            }
            loadUrl(startUrl(key))
        }
    }

    /**
     * On the claude.ai/code list, opens the chat whose title contains [title]. The list draws
     * after the page loads, so it looks for up to 20 seconds; a chat link wins over other text.
     */
    private fun pickScript(title: String) = """
        (function(){
          var want = ${org.json.JSONObject.quote(title.lowercase())}, n = 0;
          var t = setInterval(function(){
            if (++n > 40 || location.pathname.replace(/\/$/, '') !== '/code') return clearInterval(t);
            var hit = null;
            ['a[href*="/code/"]', '[role=link], [role=button], button', 'li'].forEach(function(sel){
              if (!hit) document.querySelectorAll(sel).forEach(function(e){
                var s = (e.innerText || '').toLowerCase();
                if (!hit && s.length < 300 && s.indexOf(want) >= 0) hit = e;
              });
            });
            if (hit) { clearInterval(t); if (hit.href) location.href = hit.href; else hit.click(); }
          }, 500);
        })();
    """.trimIndent()

    /** The sign-in popup: shown full screen above the panel, closed when the page closes it. */
    private inner class Popups : WebChromeClient() {
        private var shown: Dialog? = null

        @SuppressLint("SetJavaScriptEnabled")
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            val popup = WebView(activity).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.javaScriptCanOpenWindowsAutomatically = true
                settings.userAgentString = view.settings.userAgentString
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                webViewClient = object : WebViewClient() {
                    // Sign-in that finishes back on claude.ai inside the popup: carry on in the tab.
                    override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                        val u = req.url
                        if (u.host == "claude.ai" && !u.path.orEmpty().startsWith("/api/")) {
                            CookieManager.getInstance().flush()
                            view.loadUrl(u.toString())
                            shown?.dismiss()
                            return true
                        }
                        return false
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onCloseWindow(window: WebView) { shown?.dismiss() }
                }
            }
            shown = Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar).apply {
                setContentView(popup)
                setOnDismissListener {
                    popup.destroy()
                    CookieManager.getInstance().flush()
                    // Google hands the sign-in back to the page, which then finishes it with claude.ai.
                    // Reloading right away cut that off and showed the login screen again (Nov 29),
                    // so give it time and reload only if the tab is still on a sign-in page.
                    view.postDelayed({ if (isAuth(view.url)) view.loadUrl(HOME) }, 5000)
                }
                show()
            }
            (resultMsg.obj as WebView.WebViewTransport).webView = popup
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) { shown?.dismiss() }
    }
}
