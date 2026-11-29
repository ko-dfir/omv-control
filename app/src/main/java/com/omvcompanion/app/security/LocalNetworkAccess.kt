package com.omvcompanion.app.security

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/**
 * Android 17 (API 37) blocks connections to local-network addresses (192.168.x.x, 10.x, .local)
 * for apps targeting SDK 37 unless they hold ACCESS_LOCAL_NETWORK. Blocked TCP connects time out.
 */
object LocalNetworkAccess {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
    private const val FIRST_ENFORCING_SDK = 37

    fun required(): Boolean = Build.VERSION.SDK_INT >= FIRST_ENFORCING_SDK

    fun granted(context: Context): Boolean =
        !required() || ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    const val BLOCKED_MESSAGE = "Android is blocking access to your local network. Allow OMV Control to find and connect to devices on your local network (Settings → Apps → OMV Control → Permissions → Nearby devices)."
}

/** Requests local-network access once at startup and shows an explanation bar while it is denied. */
@Composable
fun LocalNetworkPermissionGate(content: @Composable () -> Unit) {
    if (!LocalNetworkAccess.required()) { content(); return }
    val context = LocalContext.current
    var granted by remember { mutableStateOf(LocalNetworkAccess.granted(context)) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    // The user may grant it in system settings while the app is in the background.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = LocalNetworkAccess.granted(context) }
    LaunchedEffect(Unit) { if (!granted && !asked) { asked = true; launcher.launch(LocalNetworkAccess.PERMISSION) } }
    Column(Modifier.fillMaxSize()) {
        if (!granted) Surface(color = MaterialTheme.colorScheme.errorContainer) {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Local network access is off", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                    Text("OMV Control can't reach servers on your home network until you allow access to nearby devices.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                }
                TextButton({
                    // After a denial Android may not show the dialog again, so fall back to the app's settings page.
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Settings") }
                Button({ launcher.launch(LocalNetworkAccess.PERMISSION) }) { Text("Allow") }
            }
        }
        // The bar already covers the status bar; don't let the screens below pad for it again.
        Box(Modifier.weight(1f).then(if (granted) Modifier else Modifier.consumeWindowInsets(WindowInsets.statusBars))) { content() }
    }
}
