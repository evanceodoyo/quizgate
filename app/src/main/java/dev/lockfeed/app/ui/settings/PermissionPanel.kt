package dev.lockfeed.app.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.lockfeed.app.block.GateAccessibilityService
import dev.lockfeed.app.block.Permissions
import dev.lockfeed.app.block.UsagePollingService
import dev.lockfeed.app.data.Settings
import dev.lockfeed.app.ui.common.SectionCard
import dev.lockfeed.app.ui.common.SwitchRow
import dev.lockfeed.app.ui.common.container
import kotlinx.coroutines.launch

@Composable
private fun StatusLine(label: String, ok: Boolean) {
    Row(Modifier.heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = null,
            tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        Text("$label: ${if (ok) "on" else "off"}", modifier = Modifier.padding(start = 8.dp))
    }
}

/** Explains and opens the settings the detectors need. Used in onboarding and in Settings. */
@Composable
fun PermissionPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val c = container()
    val scope = rememberCoroutineScope()
    val settings by c.settings.settings.collectAsState(initial = Settings())
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        scope.launch { UsagePollingService.startIfWanted(c.app) }
        onPauseOrDispose { }
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        refresh++
        scope.launch { UsagePollingService.startIfWanted(c.app) }
    }
    // Read after `refresh` so statuses update when returning from system settings.
    val a11y = refresh.let { Permissions.accessibilityEnabled(context) }
    val usage = refresh.let { Permissions.hasUsageAccess(context) }
    val overlay = refresh.let { Permissions.canDrawOverlays(context) }
    val notif = refresh.let { Permissions.hasNotifications(context) }
    val connected by GateAccessibilityService.connected.collectAsState()

    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SectionCard {
            Text("Accessibility service", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(
                "LockFeed uses Android's accessibility service only to notice when a locked app opens, so it can " +
                    "show the quiz first. It is set so it cannot read what is on your screen, and nothing leaves your phone."
            )
            StatusLine("LockFeed app gate", a11y || connected)
            Button(
                onClick = { context.startActivity(Permissions.accessibilitySettings()) },
                modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp),
            ) { Text("Open accessibility settings") }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            SectionCard {
                Text("Switch greyed out?", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                Text(
                    "Android restricts this setting for apps installed outside Google Play.\n" +
                        "1. Open App info.\n2. Tap the three-dot menu at the top right.\n" +
                        "3. Choose Allow restricted settings and confirm.\n4. Come back and turn on LockFeed app gate."
                )
                OutlinedButton(
                    onClick = { context.startActivity(Permissions.appInfo(context)) },
                    modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp),
                ) { Text("Open App info") }
            }
        }
        SectionCard {
            Text("Fallback detector", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(
                "Use this if the accessibility service can't be turned on, for example when Advanced Protection " +
                    "(Android 17 and later) blocks apps that aren't accessibility tools. It checks the app in front " +
                    "once a second while the screen is on, and shows a notification while it runs."
            )
            SwitchRow(
                title = "Use the fallback detector",
                checked = settings.useFallback,
                onCheckedChange = { on ->
                    scope.launch {
                        c.settings.setUseFallback(on)
                        if (on) UsagePollingService.startIfWanted(c.app) else UsagePollingService.stop(c.app)
                    }
                },
            )
            if (settings.useFallback) {
                PermissionRow("Usage access", usage) { context.startActivity(Permissions.usageAccessSettings()) }
                PermissionRow("Display over other apps", overlay) { context.startActivity(Permissions.overlaySettings(context)) }
                if (Build.VERSION.SDK_INT >= 33) {
                    PermissionRow("Notifications", notif) { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean, onGrant: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { StatusLine(label, granted) }
        if (!granted) OutlinedButton(onClick = onGrant, modifier = Modifier.heightIn(min = 48.dp)) { Text("Allow") }
    }
}
