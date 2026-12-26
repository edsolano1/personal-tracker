package com.edsolano.tracker.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.edsolano.tracker.wallet.Balances
import com.edsolano.tracker.wallet.BankAlerts
import com.edsolano.tracker.wallet.BankListener

/** Turning instant spending alerts on, from the bottom of the screen. [granted] is re-read each time he comes back. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertsSheet(granted: Boolean, onClose: () -> Unit) {
    val c = LocalContext.current
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Instant spending alerts", style = MaterialTheme.typography.titleLarge)
            if (!granted) {
                Text("When your bank's app reports a purchase, Tracker shows one alert with what's left to spend and clears the bank's.")
                Text("Android will ask you to let Tracker read notifications. It only looks at your bank apps and Samsung Wallet, and what it reads stays on this phone.", color = soft)
                Text("Keep purchase alerts on in each bank's app. Tracker gets them from there.", color = soft)
                BalancesSwitch()
                Button(onClick = { openAccess(c) }, Modifier.fillMaxWidth()) { Text("Turn on") }
                TextButton(onClick = onClose, Modifier.fillMaxWidth()) { Text("Not now") }
            } else {
                var replace by remember { mutableStateOf(BankAlerts.replaces(c)) }
                var tested by remember { mutableStateOf<Boolean?>(null) }
                val banks = BankAlerts.banks(c)
                Text("On. " + (BankAlerts.lastCaught(c)?.let { "Last purchase: $it" } ?: "Waiting for your next purchase."))
                Text("Tap to pay: " + (BankAlerts.lastTap(c) ?: "waiting for your first tap"))
                BankAlerts.unreadTap(c)?.let { Text("Couldn't read: $it", color = soft, style = small) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Clear the bank's pop-up")
                        Text("Only for purchases. Fraud and other messages stay.", color = soft, style = small)
                    }
                    Switch(checked = replace, onCheckedChange = { replace = it; BankAlerts.setReplaces(c, it) })
                }
                BalancesSwitch()
                banks.forEach { (pkg, name) ->
                    OutlinedButton(onClick = { openBank(c, pkg) }, Modifier.fillMaxWidth()) { Text("Set $name to silent") }
                }
                if (banks.isNotEmpty()) {
                    Text("Pick Silent, not Off. If a bank's notifications are off, Tracker can't see them.", color = soft, style = small)
                }
                OutlinedButton(onClick = { tested = BankAlerts.sample(c) }, Modifier.fillMaxWidth()) { Text("Show a test alert") }
                if (tested == false) {
                    Text("Tracker's own notifications are off. Turn them on in the phone's settings.", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onClose, Modifier.fillMaxWidth()) { Text("Done") }
            }
        }
    }
}

/** The quiet one with his balances. Swiping it away only lasts until morning, so this turns it off for good. */
@Composable
private fun BalancesSwitch() {
    val c = LocalContext.current
    var on by remember { mutableStateOf(Balances.on(c)) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Balances in the notification panel", Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = on, onCheckedChange = { on = it; Balances.setOn(c, it) })
    }
    var lock by remember { mutableStateOf(Balances.onLock(c)) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Wallet number on the lock screen", Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked = lock, onCheckedChange = { lock = it; Balances.setOnLock(c, it) })
    }
}

private fun openAccess(c: Context) {
    val mine = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(c, BankListener::class.java).flattenToString())
    runCatching { c.startActivity(mine) }
        .onFailure { runCatching { c.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
}

private fun openBank(c: Context, pkg: String) {
    runCatching { c.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg)) }
}
