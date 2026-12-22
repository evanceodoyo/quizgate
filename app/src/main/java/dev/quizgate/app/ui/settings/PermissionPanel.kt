package dev.quizgate.app.ui.settings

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
import androidx.compose.material3.ProvideTextStyle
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
import dev.quizgate.app.block.GateAccessibilityService
import dev.quizgate.app.block.Permissions
import dev.quizgate.app.block.UsagePollingService
import dev.quizgate.app.data.Settings
import dev.quizgate.app.ui.theme.LocalFeedback
import androidx.compose.foundation.layout.size
import dev.quizgate.app.ui.common.SectionCard
import dev.quizgate.app.ui.common.SwitchRow
import dev.quizgate.app.ui.common.container
import kotlinx.coroutines.launch

@Composable
private fun StatusLine(label: String, ok: Boolean) {
    Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = null,
            tint = if (ok) LocalFeedback.current.rightStrong else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(22.dp),
        )
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 10.dp).weight(1f))
        Text(
            if (ok) "On" else "Off",
            style = MaterialTheme.typography.labelLarge,
            color = if (ok) LocalFeedback.current.rightStrong else MaterialTheme.colorScheme.error,
        )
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

    ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard {
            Text("Accessibility service", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(
                "Lets QuizGate see when a locked app opens. It can't read your screen."
            )
            StatusLine("QuizGate", a11y || connected)
            if (a11y || connected) {
                OutlinedButton(
                    onClick = { context.startActivity(Permissions.accessibilitySettings()) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Accessibility settings") }
            } else {
                Button(
                    onClick = { context.startActivity(Permissions.accessibilitySettings()) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Turn on") }
            }
        }
        if (Build.VERSION.SDK_INT >= 33 && !(a11y || connected)) {
            SectionCard {
                Text("Switch greyed out?", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                Text(
                    "1. Open App info.\n2. Tap ⋮ at the top right.\n" +
                        "3. Choose Allow restricted settings.\n4. Come back and turn it on."
                )
                OutlinedButton(
                    onClick = { context.startActivity(Permissions.appInfo(context)) },
                    modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp),
                ) { Text("Open App info") }
            }
        }
        // Only worth showing when the accessibility service isn't working, or the fallback is already on.
        if (!(a11y || connected) || settings.useFallback) SectionCard {
            Text("Fallback detector", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(
                "For when the accessibility service can't be turned on. Shows a notification while running."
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
}

@Composable
private fun PermissionRow(label: String, granted: Boolean, onGrant: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { StatusLine(label, granted) }
        if (!granted) OutlinedButton(onClick = onGrant, modifier = Modifier.padding(start = 8.dp).heightIn(min = 48.dp)) { Text("Allow") }
    }
}
