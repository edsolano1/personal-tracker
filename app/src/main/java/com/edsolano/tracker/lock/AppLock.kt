package com.edsolano.tracker.lock

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle

/**
 * The wallet opens with his fingerprint, or the phone's own PIN when the finger won't read.
 * Android does the checking; the app only hears yes or no.
 *
 * It asks on a fresh start and after a minute away, so a quick trip to the bank's app and back
 * doesn't ask again. The state lives here, not in the activity, because folding the phone
 * rebuilds the activity.
 */
object AppLock {
    const val GRACE = 60_000L

    var locked by mutableStateOf(true)
        private set
    private var leftAt: Long? = null
    private var asking: CancellationSignal? = null
    private var askedBy: ComponentActivity? = null

    fun shouldLock(locked: Boolean, leftAt: Long?, now: Long) = locked || (leftAt != null && now - leftAt >= GRACE)

    /** The app went out of sight. */
    fun left() { if (!locked) leftAt = SystemClock.elapsedRealtime() }

    /** The app is coming back into sight; settles whether it's locked before anything is drawn. */
    fun back(c: Context) {
        // With no PIN or fingerprint on the phone there's nothing to check against.
        val secure = c.getSystemService(KeyguardManager::class.java).isDeviceSecure
        locked = secure && shouldLock(locked, leftAt, SystemClock.elapsedRealtime())
        leftAt = null
    }

    /**
     * Android closes a prompt shown while the screen is off or the app is still coming up, faster
     * than anyone could. That isn't him saying no, so it asks again, a few times at most.
     */
    fun ask(a: ComponentActivity, tries: Int = 3) {
        if (!locked || asking != null || !a.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        val began = SystemClock.elapsedRealtime()
        val stop = CancellationSignal()
        asking = stop
        askedBy = a
        val done = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (asking === stop) asking = null
                locked = false
            }
            override fun onAuthenticationError(code: Int, why: CharSequence) {  // canceled, or too many tries
                if (asking === stop) asking = null
                val tooFast = SystemClock.elapsedRealtime() - began < 600 &&
                    (code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED || code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED)
                Log.i("AppLock", "not unlocked: $code" + if (tooFast) " (closed by Android)" else "")
                if (tooFast && tries > 1) a.window.decorView.postDelayed({ ask(a, tries - 1) }, 300)
            }
        }
        runCatching {
            BiometricPrompt.Builder(a)
                .setTitle("Unlock your wallet")
                .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
                .setConfirmationRequired(false)
                .build()
                .authenticate(stop, a.mainExecutor, done)
        }.onFailure { asking = null; Log.w("AppLock", "couldn't ask", it) }
    }

    /** The screen that asked is going away (the phone was folded); the next one asks again. */
    fun drop(a: ComponentActivity) { if (askedBy === a) { asking?.cancel(); asking = null; askedBy = null } }
}
