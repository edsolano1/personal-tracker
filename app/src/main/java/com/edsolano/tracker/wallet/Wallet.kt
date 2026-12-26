package com.edsolano.tracker.wallet

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.edsolano.tracker.MainActivity
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/**
 * The Money tab is the wallet page on GitHub Pages, rebuilt hourly from Plaid by the
 * "wallet" repo. Its numbers are encrypted; the key lives only in this app's private
 * prefs ("wallet-link"/"key", set over adb) and travels in the link's #fragment.
 * The app only reads what the page shows (the big number, the status pill, the newest
 * charge) so it can send notifications.
 */
object Wallet {
    const val PAGE = "https://edsolano1.github.io/wallet/"

    fun url(context: Context): String =
        PAGE + (context.getSharedPreferences("wallet-link", Context.MODE_PRIVATE)
            .getString("key", null)?.let { "#k=$it" } ?: "")
    const val CHANNEL = "wallet"

    /** When a page last finished handing over its numbers. */
    @Volatile var readAt = 0L

    /**
     * Runs in every frame (the wallet lives in an iframe on claude.ai) and reports what
     * the page shows every few seconds once it has loaded.
     */
    private const val WATCH = """
        (function(){
          if (window.__trackerWatch) return; window.__trackerWatch = true;
          setInterval(function(){
            var big = document.getElementById('big');
            if (!big || !window.Tracker) return;
            if (big.classList.contains('skel')) return;
            var t = function(id){ var e = document.getElementById(id); return e && !e.hidden ? e.textContent.trim() : ''; };
            var row = document.querySelector('#list .row');
            var first = row ? Array.prototype.map.call(row.children, function(c){ return c.textContent.trim(); }).join(' | ') : '';
            var ask = document.getElementById('ask');
            window.Tracker.report(big.textContent.trim(), t('pill'), t('eyebrow'), first, t('updated'), ask ? ask.textContent.trim() : '');
          }, 3000);
        })();
    """

    fun createChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Spending money", NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun newWebView(context: Context, onReport: ((String) -> Unit)? = null): WebView {
        val web = WebView(context)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE  // always show the newest page
        web.settings.javaScriptCanOpenWindowsAutomatically = true
        // Google refuses sign-in inside an embedded browser, so look like Chrome; the
        // email code sign-in on claude.ai works either way.
        web.settings.userAgentString = web.settings.userAgentString.replace("; wv)", ")")
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        WebView.setWebContentsDebuggingEnabled(true)
        web.settings.setSupportMultipleWindows(true)
        web.webViewClient = WebViewClient()
        web.webChromeClient = Popups(context)
        web.addJavascriptInterface(Bridge(context.applicationContext, onReport), "Tracker")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, WATCH, setOf("*"))
        }
        return web
    }

    // Sign-in pages stay in the app; anything else (Chase, Ally) opens in its own app.
    private val SIGN_IN = listOf("google.com", "gstatic.com", "googleusercontent.com", "claude.ai", "apple.com")

    private fun signIn(u: Uri): Boolean {
        val h = u.host ?: return false
        return u.scheme == "https" && SIGN_IN.any { h == it || h.endsWith(".$it") }
    }

    private fun openOutside(context: Context, u: Uri) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /**
     * Google's sign-in opens a popup window. A WebView drops popups unless the app makes
     * one, so show it full screen in a dialog and close it when the page says so.
     * Other new-window links, like the money popup's Open Chase and Open Ally, go to the
     * bank's own app (or the browser): inside a WebView the bank's sign-in had no saved
     * login or passkey, so it was a dead end (2026-11-22).
     */
    private class Popups(val context: Context) : WebChromeClient() {
        private var dialog: android.app.Dialog? = null

        @SuppressLint("SetJavaScriptEnabled")
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean {
            val hit = view.hitTestResult
            if (hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE || hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                val link = hit.extra?.let(Uri::parse)
                if (link != null && !signIn(link)) {
                    openOutside(view.context, link)
                    return false
                }
            }
            var left = false
            val popup = WebView(view.context)
            popup.settings.javaScriptEnabled = true
            popup.settings.domStorageEnabled = true
            popup.settings.javaScriptCanOpenWindowsAutomatically = true
            popup.settings.userAgentString = view.settings.userAgentString
            CookieManager.getInstance().setAcceptThirdPartyCookies(popup, true)
            popup.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                    if (signIn(req.url)) return false
                    left = true
                    openOutside(v.context, req.url)
                    dialog?.dismiss()
                    return true
                }
            }
            popup.webChromeClient = object : WebChromeClient() {
                override fun onCloseWindow(window: WebView) {
                    dialog?.dismiss()
                }
            }
            dialog = android.app.Dialog(view.context, android.R.style.Theme_DeviceDefault_NoActionBar).apply {
                setContentView(popup)
                setOnDismissListener { popup.destroy(); if (!left) view.reload() }
                show()
            }
            (resultMsg.obj as WebView.WebViewTransport).webView = popup
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) {
            dialog?.dismiss()
        }
    }

    private class Bridge(val context: Context, val onReport: ((String) -> Unit)?) {
        @JavascriptInterface
        fun report(big: String, pill: String, eyebrow: String, first: String, updated: String, ask: String) {
            Alerts.seen(context, big, pill, eyebrow, first)
            Alerts.asked(context, ask)
            onReport?.invoke(updated)
        }

        /** What's left and the recent charges, so instant alerts can say what's left (BankAlerts). */
        @JavascriptInterface
        fun charges(json: String) = BankAlerts.page(context, json)

        /** The last five purchases and their pictures, for the home screen widget. */
        @JavascriptInterface
        fun recent(json: String) {
            BankAlerts.recent(context, json)
            readAt = System.currentTimeMillis()
        }

        /** What's in every account, for the notification panel (Balances). */
        @JavascriptInterface
        fun balances(json: String) = Balances.page(context, json)

        /** Purchases the bank's app reported that the page's own numbers ([json]) don't have yet. */
        @JavascriptInterface
        fun waiting(json: String): String = BankAlerts.waiting(context, json)

        /** What needs him now (checking short, a bank to reconnect), each alerted once. */
        @JavascriptInterface
        fun notes(json: String) = Alerts.notes(context, json)
    }

    fun schedule(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "wallet-check", ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<WalletCheckWorker>(1, TimeUnit.HOURS).build(),
        )
    }
}

/** Decides when what the page shows is worth a notification. */
object Alerts {
    private fun amount(s: String): Double? =
        s.replace("−", "-").replace(Regex("[^0-9.-]"), "").toDoubleOrNull()

    @Synchronized
    fun seen(context: Context, big: String, pill: String, eyebrow: String, first: String) {
        val p = context.getSharedPreferences("wallet", Context.MODE_PRIVATE)
        val lastPill = p.getString("pill", null)
        val lastFirst = p.getString("first", null)
        val lastBig = p.getString("big", null)
        p.edit().putString("pill", pill).putString("first", first).putString("big", big)
            .putLong("seenAt", System.currentTimeMillis()).apply()
        if (lastBig == null) return // first look ever: nothing to compare against

        val headline = if (eyebrow.startsWith("Out")) "Out of spending money" else "$big ${eyebrow.lowercase()}"
        when {
            pill.isNotBlank() && pill != lastPill -> notify(context, 1, pill, headline, "home", if (pill.startsWith("Over")) Occasion.HIT else Occasion.OUT)
            // Already announced the moment the bank reported it.
            first.isNotBlank() && first != lastFirst &&
                BankAlerts.alreadyTold(context, first.substringBefore(" | "), first.split(" | ").getOrNull(1)?.let(::amount)) -> Unit
            first.isNotBlank() && first != lastFirst && !first.contains("+") ->
                notify(context, 2, first.substringBefore(" | ") + " " + first.split(" | ").getOrElse(1) { "" }, headline, "charges", Occasion.OUT)
            !BankAlerts.toldRecently(context) && amount(big) != null && amount(lastBig) != null && amount(big)!! < amount(lastBig)!! - 0.5 ->
                notify(context, 2, "Spending money now $big", headline, "charges", Occasion.OUT)
        }
    }

    /**
     * The page's list of things worth an alert: [{id, title, text, go, kind}], where kind picks the picture (Occasion). Each id alerts once and has its
     * own spot in the shade, so two at once don't replace each other. One that's off the list was taken
     * care of, so its alert goes away. It only counts as told once Android really posted it.
     */
    @Synchronized
    fun notes(context: Context, json: String) {
        val list = runCatching { org.json.JSONArray(json) }.getOrNull() ?: return
        val p = context.getSharedPreferences("wallet-alerts", Context.MODE_PRIVATE)
        val items = List(list.length()) { list.optJSONObject(it) }.filterNotNull().filter { it.optString("id").isNotBlank() }
        val now = items.map { it.optString("id") }.toSet()
        // A set has no order, so what's still on the list is what has to stay remembered.
        var told = p.getStringSet("told", emptySet()).orEmpty()
        var up = p.getStringSet("up", emptySet()).orEmpty()
        (up - now).forEach { NotificationManagerCompat.from(context).cancel(4000 + slot(it)) }
        up = up intersect now
        for (n in items) {
            val key = n.optString("id")
            if (key in told) continue
            // The bank's pop-up already said this budget broke, so it only gets remembered.
            val said = n.optString("name").isNotEmpty() && BankAlerts.hitTold(context, n.optString("name"), n.optDouble("over", 0.0))
            if (!said && !notify(context, slot(key), n.optString("title"), n.optString("text"), n.optString("go"), Occasion.of(n.optString("kind")), once = true)) continue
            told = ((told - now).toList().takeLast(80) + (told intersect now) + key).toSet()
            up = up + key
        }
        p.edit().putStringSet("told", told).putStringSet("up", up).apply()
    }

    /** Where an alert sits: 1 to 3 are the fixed ones below, so these start at 100. */
    private fun slot(key: String) = 100 + (key.hashCode() and 0xFFFFF)

    /** "Was this split?" — once per question, tapping opens Money where the page asks it. */
    @Synchronized
    fun asked(context: Context, ask: String) {
        val p = context.getSharedPreferences("wallet", Context.MODE_PRIVATE)
        if (ask.isBlank() || ask == p.getString("ask", null)) return
        p.edit().putString("ask", ask).apply()
        notify(context, 3, ask, "Tap to answer in Money", "ask", Occasion.ASK)
    }

    /**
     * Two copies of the Money page report every few seconds (the Money tab and the one that
     * keeps Home's number fresh). If they ever disagree, the values flip back and forth, and
     * each flip used to buzz the phone (2026-11-20). So an alert fires once: the same one is
     * never repeated within 6 hours, and money alerts are at most one per 2 minutes.
     */
    private const val QUIET = 6 * 60 * 60 * 1000L
    private fun fresh(context: Context, id: Int, title: String): Boolean {
        val p = context.getSharedPreferences("wallet-alerts", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val key = "$id|${title.trim()}"
        val recent = (p.getStringSet("recent", emptySet()) ?: emptySet())
            .filter { now - (it.substringAfterLast("@").toLongOrNull() ?: 0L) < QUIET }
        if (recent.any { it.substringBeforeLast("@") == key }) return false
        if (id != 3 && now - p.getLong("any", 0L) < 2 * 60 * 1000L) return false
        val e = p.edit().putStringSet("recent", (recent + "$key@$now").takeLast(40).toSet())
        if (id != 3) e.putLong("any", now)
        e.apply()
        return true
    }

    /** [go] is where tapping it lands in the wallet (see the page's walletGo): "home", "charges", "ask". */
    private fun notify(context: Context, id: Int, title: String, text: String, go: String, what: Occasion, once: Boolean = false): Boolean {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        // The page's own list is already told once each, so it doesn't wait its turn.
        if (!once && !fresh(context, id, title)) return false
        val open = PendingIntent.getActivity(
            context, 4000 + id, Intent(context, MainActivity::class.java).putExtra("go", go),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, Wallet.CHANNEL)
            .setSmallIcon(what.icon)
            .setColor(what.color)
            .setContentTitle(title.trim())
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(!once)
            .setLocalOnly(Watch.shows(context, what))
            .build()
        return runCatching { NotificationManagerCompat.from(context).notify(4000 + id, n) }.isSuccess
            .also { if (it) Watch.alert(context, title, text, what) }
    }
}

/**
 * Opens the wallet page off screen about once an hour so a new charge can notify even
 * when the app is closed. Best effort: Android may run it later than asked.
 */
class WalletCheckWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    companion object {
        /** Right away, because the watch asked. */
        fun now(c: Context) {
            WorkManager.getInstance(c).enqueueUniqueWork(
                "watch-check", ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<WalletCheckWorker>().setInputData(workDataOf("why" to "watch"))
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build(),
            )
        }

        /** The page just asked the banks for newer numbers. They take a minute or two, so look once more for them. */
        private fun again(c: Context) {
            WorkManager.getInstance(c).enqueueUniqueWork(
                "watch-check-again", ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<WalletCheckWorker>().setInputData(workDataOf("why" to "again")).setInitialDelay(150, TimeUnit.SECONDS).build(),
            )
        }
    }

    override suspend fun doWork(): Result {
        val why = inputData.getString("why")
        val began = System.currentTimeMillis()
        val main = Handler(Looper.getMainLooper())
        var web: WebView? = null
        main.post {
            web = Wallet.newWebView(applicationContext).also {
                it.layout(0, 0, 1080, 2400)
                it.loadUrl(Wallet.url(applicationContext))
            }
        }
        if (why == null) delay(45_000) // long enough for the page to sign in, ask Monarch and report twice
        else {
            // Someone's looking at the watch: answer the moment the page has handed over its numbers.
            while (Wallet.readAt < began && System.currentTimeMillis() - began < 30_000) delay(150)
            if (why == "watch") Watch.answer(applicationContext, busy = false)
            delay(7_000) // the page's own reports, and its request to the banks
            if (why == "watch" && BankAlerts.behind(applicationContext)) again(applicationContext)
        }
        main.post { web?.destroy() }
        com.edsolano.tracker.widget.WalletWidget.refresh(applicationContext)
        Balances.show(applicationContext)
        return Result.success()
    }
}
