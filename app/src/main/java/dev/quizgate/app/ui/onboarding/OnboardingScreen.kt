package dev.quizgate.app.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.quizgate.app.data.ChangeOutcome
import dev.quizgate.app.ui.apps.AppsScreen
import dev.quizgate.app.ui.categories.CategoriesScreen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.graphics.vector.ImageVector
import dev.quizgate.app.ui.common.LeadingIcon
import dev.quizgate.app.block.GateAccessibilityService
import dev.quizgate.app.block.Permissions
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.quizgate.app.ui.common.ListGroup
import dev.quizgate.app.ui.common.ListRow
import dev.quizgate.app.ui.common.PrimaryButton
import dev.quizgate.app.ui.common.RowDivider
import dev.quizgate.app.ui.settings.PermissionPanel

private data class Step(val eyebrow: String, val title: String, val subtitle: String)

private val STEPS = listOf(
    Step("Welcome", "Welcome to QuizGate", "A short quiz before the apps that eat your time."),
    Step("Step 1 of 3", "Choose apps to lock", "The ones you open without thinking."),
    Step("Step 2 of 3", "Choose your topics", "Quizzes use the ones that are on."),
    Step("Step 3 of 3", "Turn on the app gate", "So QuizGate knows when a locked app opens."),
)

/** Welcome, permission steps, app picker and category picker. */
@Composable
fun OnboardingScreen(onOutcome: (ChangeOutcome) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = step > 0) { step-- }
    val s = STEPS[step]
    val connected by GateAccessibilityService.connected.collectAsStateWithLifecycle()
    var enabled by remember { mutableStateOf(false) }
    val context = LocalContext.current
    LifecycleResumeEffect(Unit) {
        enabled = Permissions.accessibilityEnabled(context)
        onPauseOrDispose { }
    }
    val gateOn = connected || enabled
    Column(modifier.fillMaxSize()) {
        LinearProgressIndicator(
            progress = { (step + 1f) / STEPS.size },
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            drawStopIndicator = {},
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
        )
        if (step > 0) {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                Text(s.eyebrow, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(4.dp))
                Text(s.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                Spacer(Modifier.height(4.dp))
                Text(s.subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(Modifier.weight(1f)) {
            when (step) {
                0 -> Welcome(s)
                1 -> AppsScreen(onOutcome, showHeader = false)
                2 -> CategoriesScreen(onOutcome, showHeader = false)
                else -> PermissionPanel(Modifier.verticalScroll(rememberScrollState()).padding(16.dp))
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (step > 0) {
                TextButton(onClick = { step-- }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Back") }
            }
            PrimaryButton(
                when {
                    step == 0 -> "Get started"
                    step < STEPS.lastIndex -> "Next"
                    gateOn -> "Finish"
                    else -> "Finish without it"
                },
                onClick = { if (step < STEPS.lastIndex) step++ else onDone() },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun Welcome(s: Step) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(Modifier.height(16.dp))
        LeadingIcon(
            Icons.Outlined.Lock,
            container = MaterialTheme.colorScheme.primaryContainer,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            size = 64.dp,
        )
        Text(s.title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        Text(s.subtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        ListGroup {
            Feature(Icons.Outlined.Quiz, "Open a locked app", "Get 4 of 5 questions right")
            RowDivider()
            Feature(Icons.Outlined.Timer, "Use it for 15 minutes", "Then it locks again")
            RowDivider()
            Feature(Icons.Outlined.WifiOff, "Private", "No accounts, no tracking")
        }
    }
}

@Composable
private fun Feature(icon: ImageVector, title: String, body: String) {
    ListRow(title, supporting = body, leading = { LeadingIcon(icon) })
}
