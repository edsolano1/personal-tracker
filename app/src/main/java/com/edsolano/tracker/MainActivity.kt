package com.edsolano.tracker

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.edsolano.tracker.lock.AppLock
import com.edsolano.tracker.lock.LockScreen
import com.edsolano.tracker.ui.TrackerTheme
import kotlinx.coroutines.launch

/** The web app: the wallet full screen plus the Claude button (finance only since 0.13.0). */
private const val WEB_APP = "https://edsolano1.github.io/personal-tracker/"

class MainActivity : ComponentActivity() {
    private var lastUpdateCheck = 0L
    private var alertsOpen by mutableStateOf(false)
    private var alertsOn by mutableStateOf(false)

    /** Where a tapped money alert should land in the wallet; the page takes it once it's ready. */
    @Volatile private var pendingGo: String? = null

    /** Kept loaded so the money alerts stay fresh; the page reports what it shows through `Tracker`. */
    private val walletWeb by lazy {
        com.edsolano.tracker.wallet.Wallet.newWebView(this).also {
            it.loadUrl(com.edsolano.tracker.wallet.Wallet.url(this@MainActivity))
        }
    }

    /**
     * The screen itself is a web page (edsolano1.github.io/personal-tracker), so a change to it
     * reaches the phone without an install. It shows the wallet and the Claude button.
     */
    private val appWeb by lazy {
        android.webkit.WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
            setBackgroundColor(android.graphics.Color.parseColor("#0E1411"))
            addJavascriptInterface(AppBridge(), "App")
            webViewClient = android.webkit.WebViewClient()
            webChromeClient = android.webkit.WebChromeClient()
            loadUrl(WEB_APP)
        }
    }

    private val chat by lazy { com.edsolano.tracker.chat.ChatPanel(this) }

    private inner class AppBridge {
        @android.webkit.JavascriptInterface
        fun walletUrl(): String = com.edsolano.tracker.wallet.Wallet.url(this@MainActivity)

        @android.webkit.JavascriptInterface
        fun version(): String = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()

        /** For the wallet's Notifications list: "on" or "off", and the panel that changes it. */
        @android.webkit.JavascriptInterface
        fun alerts(): String = if (com.edsolano.tracker.wallet.BankAlerts.granted(this@MainActivity)) "on" else "off"

        /** The wallet page asks this after each load: the spot a tapped alert points at, once. */
        @android.webkit.JavascriptInterface
        fun takeGo(): String = synchronized(this@MainActivity) { pendingGo.orEmpty().also { pendingGo = null } }

        @android.webkit.JavascriptInterface
        fun openAlerts() { runOnUiThread { alertsOpen = true } }

        /** The home screen widget: "on" once it's placed, "off" when it isn't, "" when his launcher can't add one. */
        @android.webkit.JavascriptInterface
        fun widget(): String = when {
            com.edsolano.tracker.widget.WalletWidget.placed(this@MainActivity) -> "on"
            android.appwidget.AppWidgetManager.getInstance(this@MainActivity).isRequestPinAppWidgetSupported -> "off"
            else -> ""
        }

        @android.webkit.JavascriptInterface
        fun addWidget() { runOnUiThread { com.edsolano.tracker.widget.WalletWidget.offer(this@MainActivity) } }

        /** The transfer list's bank buttons: the bank's own app, at its transfer or Zelle screen when it can. */
        @android.webkit.JavascriptInterface
        fun openBank(bank: String, what: String) { runOnUiThread { com.edsolano.tracker.wallet.BankApps.open(this@MainActivity, bank, what) } }

        /** The floating Claude button: the in-app chat panel, on a tab ("money", "shopping") or the last one used. */
        @android.webkit.JavascriptInterface
        fun openChat(tab: String) { runOnUiThread { if (!AppLock.locked) chat.open(tab.ifBlank { null }) } }

        /**
         * Hands a claude.ai link to Android, which opens it in the Claude app (or the browser).
         * Only https claude.ai links, since the wallet iframe can reach this bridge too.
         */
        @android.webkit.JavascriptInterface
        fun openUrl(url: String) {
            val uri = android.net.Uri.parse(url)
            if (uri.scheme != "https" || (uri.host != "claude.ai" && uri.host?.endsWith(".claude.ai") != true)) return
            runOnUiThread {
                runCatching {
                    startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
    }

    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        holdSplash()
        enableEdgeToEdge()
        // The app switcher shows a blank card instead of his balances.
        if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        // Money alerts are notifications.
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askPermissions.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        pendingGo = intent?.getStringExtra("go")
        setContent { TrackerTheme { Root() } }
    }

    /** A money alert tapped while the app is already open: go straight to its spot in the wallet. */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingGo = intent.getStringExtra("go") ?: return
        appWeb.evaluateJavascript(
            "(function(){try{var f=document.getElementById('m-frame').contentWindow;" +
                "if(f&&f.walletGo){var g=App.takeGo();if(g)f.walletGo(g)}}catch(e){}})()", null)
    }

    /**
     * Lets the splash's ring animation finish (it's short) instead of being cut off by the
     * first frame, then zooms the splash away into the app.
     */
    private fun holdSplash() {
        val until = android.os.SystemClock.uptimeMillis() + 750
        val content = findViewById<android.view.View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (android.os.SystemClock.uptimeMillis() < until) { content.postInvalidateDelayed(16); return false }
                content.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
        splashScreen.setOnExitAnimationListener { view ->
            view.animate().alpha(0f).scaleX(1.25f).scaleY(1.25f).setDuration(260)
                .setInterpolator(android.view.animation.AccelerateInterpolator())
                .withEndAction { view.remove() }.start()
        }
    }

    private var askToUnlock = false

    override fun onStart() {
        super.onStart()
        AppLock.back(this)
        askToUnlock = AppLock.locked
        if (AppLock.locked) chat.cover()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) AppLock.left()
    }

    override fun onDestroy() {
        AppLock.drop(this)
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Once per visit: closing the prompt leaves the lock screen's own button, not a loop.
        if (hasFocus && askToUnlock) { askToUnlock = false; AppLock.ask(this) }
    }

    override fun onResume() {
        super.onResume()
        alertsOn = com.edsolano.tracker.wallet.BankAlerts.granted(this)
        com.edsolano.tracker.widget.WalletWidget.refresh(this)
        if (!alertsOn && com.edsolano.tracker.wallet.BankAlerts.firstLook(this)) alertsOpen = true
        // Look for a new version every time the app comes forward, not only on a cold start
        // (Android keeps the app alive in the background, so onCreate rarely runs).
        if (System.currentTimeMillis() - lastUpdateCheck > 5 * 60_000) {
            lastUpdateCheck = System.currentTimeMillis()
            lifecycleScope.launch { com.edsolano.tracker.update.Updater.check(this@MainActivity) }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Root() {
        // Back closes whatever is open on top (a pop-up, the Story), then walks the wallet's screens, then leaves.
        BackHandler {
            appWeb.evaluateJavascript(
                "(function(){try{var f=document.getElementById('m-frame').contentWindow;return !!(f&&f.walletBack&&f.walletBack())}catch(e){return false}})()",
            ) { closed -> if (closed != "true") { if (appWeb.canGoBack()) appWeb.goBack() else finish() } }
        }
        Scaffold(containerColor = MaterialTheme.colorScheme.background) { inner ->
            androidx.compose.runtime.LaunchedEffect(Unit) { walletWeb }  // keeps the money alerts fresh
            com.edsolano.tracker.ui.WalletScreen(appWeb, Modifier.fillMaxSize().padding(inner))
            if (alertsOpen && !AppLock.locked) com.edsolano.tracker.ui.AlertsSheet(alertsOn) { alertsOpen = false }
        }
        val locked = AppLock.locked
        androidx.compose.runtime.LaunchedEffect(locked) {
            // Out of reach of touch and screen readers too, not just covered.
            appWeb.visibility = if (locked) android.view.View.INVISIBLE else android.view.View.VISIBLE
            if (!locked) {
                chat.uncover()
                kotlinx.coroutines.delay(1200)
                com.edsolano.tracker.widget.WalletWidget.offerOnce(this@MainActivity)
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            locked, enter = androidx.compose.animation.EnterTransition.None, exit = androidx.compose.animation.fadeOut(),
        ) { LockScreen { AppLock.ask(this@MainActivity) } }
        BackHandler(enabled = locked) { moveTaskToBack(true) }
    }
}
