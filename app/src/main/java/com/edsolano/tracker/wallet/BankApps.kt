package com.edsolano.tracker.wallet

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import android.util.Xml
import org.xmlpull.v1.XmlPullParser

/**
 * Opens a bank's own app, where he's signed in, as close to the right screen as that app allows.
 * It only opens the screen: nothing is filled in, and he makes the transfer himself.
 *
 * The links are ones the banks publish for their apps (their apple-app-site-association files,
 * checked Dec 22, 2026). Chase's transfer link isn't on its site; its Android app names it as
 * its schedule-a-transfer screen, and it was tested on the phone.
 */
object BankApps {
    class Bank(val pkg: String, val web: String, val links: Map<String, String>)

    val BANKS = mapOf(
        "chase" to Bank("com.chase.sig.android", "https://secure.chase.com/", 
            mapOf("transfer" to "https://secure.chase.com/web/auth/nav?navKey=requestInitiateMoneyTransfer", "zelle" to "https://www.chase.com/personal/zelle")),
        "ally" to Bank("com.ally.MobileBanking", "https://secure.ally.com/",
            mapOf("transfer" to "https://secure.ally.com/payments/transfers", "zelle" to "https://secure.ally.com/bank/pay-people")),
    )

    /** [what] is "transfer" or "zelle". Falls back to the app's front page, then to the website. */
    fun open(c: Context, bank: String, what: String): Boolean {
        val b = BANKS[bank] ?: return false
        val tries = sequence {
            b.links[what]?.let { yield("link" to Intent(Intent.ACTION_VIEW, Uri.parse(it)).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(b.pkg)) }
            shortcut(c, b.pkg, what)?.let { yield("shortcut" to it) }
            c.packageManager.getLaunchIntentForPackage(b.pkg)?.let { yield("app" to it) }
            yield("website" to Intent(Intent.ACTION_VIEW, Uri.parse(b.links[what] ?: b.web)))
        }
        return tries.any { (how, i) ->
            runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onSuccess { Log.i("BankApps", "$bank $what opened by $how") }.isSuccess
        }
    }

    /** The bank app's own shortcut for this, when it has one other apps are allowed to open. */
    private fun shortcut(c: Context, pkg: String, what: String): Intent? = runCatching {
        val pm = c.packageManager
        val res = pm.getResourcesForApplication(pkg)
        @Suppress("DEPRECATION")
        val screens = pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES or PackageManager.GET_META_DATA).activities.orEmpty()
        screens.firstNotNullOfOrNull { a ->
            a.loadXmlMetaData(pm, "android.app.shortcuts")?.use { x ->
                var name = ""
                var found: Intent? = null
                while (found == null && x.next() != XmlPullParser.END_DOCUMENT) {
                    if (x.eventType != XmlPullParser.START_TAG) continue
                    if (x.name == "shortcut") {
                        val label = x.getAttributeResourceValue(ANDROID, "shortcutShortLabel", 0)
                        name = x.getAttributeValue(ANDROID, "shortcutId").orEmpty() + " " + (if (label != 0) res.getString(label) else "")
                    } else if (x.name == "intent" && name.contains(what, ignoreCase = true)) {
                        val i = Intent.parseIntent(res, x, Xml.asAttributeSet(x))
                        val to = pm.resolveActivity(i, 0)?.activityInfo
                        if (to != null && to.exported && to.permission == null) found = i
                    }
                }
                found
            }
        }
    }.getOrNull()

    private const val ANDROID = "http://schemas.android.com/apk/res/android"
}
