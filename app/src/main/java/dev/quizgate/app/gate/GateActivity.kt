package dev.quizgate.app.gate

import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.quizgate.app.QuizGateApp
import dev.quizgate.app.quiz.QuizEngine
import dev.quizgate.app.ui.common.AppIcon
import dev.quizgate.app.ui.common.LeadingIcon
import dev.quizgate.app.ui.common.PrimaryButton
import dev.quizgate.app.ui.common.formatDuration
import dev.quizgate.app.ui.quiz.QuizFlow
import dev.quizgate.app.ui.theme.QuizGateTheme
import dev.quizgate.app.ui.theme.categoryIcon

/**
 * Covers a locked app. It is an activity rather than an overlay, so Back, rotation, large text and
 * TalkBack work normally. Leaving it always goes Home, never to the locked app.
 */
class GateActivity : ComponentActivity() {
    private val container get() = (application as QuizGateApp).container
    private val vm: GateViewModel by viewModels { viewModelFactory { initializer { GateViewModel(container) } } }
    private var focusRequest: AudioFocusRequest? = null
    private var revealing = false
    /** A walk-away is counted once per block. */
    private var walkedAway = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        readTarget(intent)
        requestAudioFocus()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave(sendHome = true)
        })
        setContent {
            QuizGateTheme {
                Surface(Modifier.fillMaxSize()) {
                    val event by vm.events.collectAsStateWithLifecycle()
                    LaunchedEffect(event) {
                        (event as? GateEvent.Reveal)?.let {
                            vm.eventHandled()
                            reveal(it.packageName)
                        }
                    }
                    GateContent(vm, onLeave = { leave(sendHome = true) })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        revealing = false
        readTarget(intent)
    }

    /** Home or Recents: the user chose to leave. The quiz stays saved for the next gate. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!revealing) leave(sendHome = false)
    }

    override fun onDestroy() {
        abandonAudioFocus()
        super.onDestroy()
    }

    private fun readTarget(intent: Intent?) {
        val pkg = intent?.getStringExtra(EXTRA_PACKAGE)
        if (pkg == null) {
            finish()
            return
        }
        walkedAway = false
        vm.setTarget(pkg)
    }

    private fun leave(sendHome: Boolean) {
        val pkg = vm.ui.value.packageName
        if (pkg.isNotEmpty()) {
            container.blockController.recordHomeExit(pkg)
            if (!walkedAway) container.blockController.recordWalkAway(pkg)
            walkedAway = true
        }
        if (sendHome) {
            startActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        finish()
    }

    /** Reveals the locked app where the user left it, launching it if it isn't in front in 500 ms. */
    private fun reveal(packageName: String) {
        revealing = true
        container.blockController.ensureRevealed(packageName)
        finishAndRemoveTask()
    }

    private fun requestAudioFocus() {
        val am = getSystemService(AudioManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setOnAudioFocusChangeListener { }
                .build()
            focusRequest = req
            am.requestAudioFocus(req)
        }
    }

    private fun abandonAudioFocus() {
        val am = getSystemService(AudioManager::class.java)
        focusRequest?.let { am.abandonAudioFocusRequest(it) }
    }

    companion object {
        const val EXTRA_PACKAGE = "package"
        const val EMERGENCY_HOLD_MS = 5_000
    }
}

@Composable
private fun GateContent(vm: GateViewModel, onLeave: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val step by vm.step.collectAsStateWithLifecycle()
    val modifier = Modifier.fillMaxSize().safeDrawingPadding()
    when (val s = step) {
        null -> GateStart(ui, vm, onLeave, modifier)
        else -> QuizFlow(
            step = s,
            onAnswer = vm.quiz::answer,
            onNext = vm.quiz::next,
            modifier = modifier,
            header = { AppTag(ui) },
            resultActions = { quiz ->
                if (quiz.passed) {
                    PrimaryButton("Open ${ui.appLabel}", onClick = vm::openApp)
                    NotNowButton(onLeave)
                } else {
                    if (ui.cooldownMillis > 0) {
                        CooldownLine(ui)
                    } else {
                        PrimaryButton("Try again", onClick = vm::backToStart)
                    }
                    Spacer(Modifier.height(4.dp))
                    NotNowButton(onLeave)
                }
            },
        )
    }
}

/** The locked app's icon and name, small, above each question. */
@Composable
private fun AppTag(ui: GateUi) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppIcon(ui.packageName, size = 24.dp)
        Spacer(Modifier.size(8.dp))
        Text(ui.appLabel, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
    }
}

private fun ordinal(n: Int): String = when {
    n % 100 in 11..13 -> "${n}th"
    n % 10 == 1 -> "${n}st"
    n % 10 == 2 -> "${n}nd"
    n % 10 == 3 -> "${n}rd"
    else -> "${n}th"
}

@Composable
private fun GateStart(ui: GateUi, vm: GateViewModel, onLeave: () -> Unit, modifier: Modifier) {
    var emergency by remember { mutableStateOf(false) }
    Column(modifier) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(64.dp))
            AppIcon(ui.packageName, size = 72.dp)
            Spacer(Modifier.height(20.dp))
            Text(
                "${ui.appLabel} is locked",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (ui.opensToday > 1) "${ordinal(ui.opensToday)} open today"
                else "Is this what you meant to do?",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(32.dp))
            if (!ui.loading) {
                val open = ui.openQuiz
                when {
                    open != null -> InfoCard(
                        Icons.Outlined.Quiz,
                        "Quiz in progress",
                        "Question ${open.answeredCount + 1} of ${open.items.size}",
                    )
                    ui.cooldownMillis > 0 -> InfoCard(
                        Icons.Outlined.Timer,
                        "Try again in ${formatDuration(ui.cooldownMillis)}",
                        null,
                    )
                    else -> InfoCard(
                        Icons.Outlined.Quiz,
                        "Get ${ui.quiz.passMark} of ${ui.quiz.questionCount} right",
                        "Unlocks for ${ui.quiz.unlockMinutes} minutes",
                    ) { TopicPicker(ui, vm) }
                }
            }
            ui.message?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                ui.loading -> Unit
                ui.openQuiz != null -> PrimaryButton("Resume quiz", onClick = vm::start)
                ui.cooldownMillis > 0 -> Unit
                else -> PrimaryButton("Start quiz", onClick = vm::start)
            }
            NotNowButton(onLeave)
            if (!ui.loading) {
                TextButton(onClick = { emergency = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Emergency access", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (emergency) EmergencySheet(ui, vm, onDismiss = { emergency = false })
}

@Composable
private fun NotNowButton(onLeave: () -> Unit, text: String = "Not now") {
    OutlinedButton(onClick = onLeave, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(text) }
}

@Composable
private fun InfoCard(icon: ImageVector, title: String, body: String?, extra: (@Composable () -> Unit)? = null) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            LeadingIcon(icon)
            Spacer(Modifier.size(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                body?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        if (extra != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            extra()
        }
    }
}

/** "Topic: Mixed", opening a menu of the categories that are on. */
@Composable
private fun TopicPicker(ui: GateUi, vm: GateViewModel) {
    var open by remember { mutableStateOf(false) }
    val selected = ui.categories.firstOrNull { it.id == ui.selectedCategory }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = "Choose topic") { open = true }
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Topic", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Icon(
                selected?.let { categoryIcon(it.id) } ?: Icons.Outlined.Shuffle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.size(8.dp))
            Text(selected?.name ?: "Mixed", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Mixed") },
                leadingIcon = { Icon(Icons.Outlined.Shuffle, contentDescription = null) },
                trailingIcon = { if (selected == null) Icon(Icons.Filled.Check, contentDescription = "Selected") },
                onClick = { vm.selectCategory(null); open = false },
            )
            ui.categories.forEach { cat ->
                DropdownMenuItem(
                    text = { Text(cat.name) },
                    leadingIcon = { Icon(categoryIcon(cat.id), contentDescription = null) },
                    trailingIcon = { if (cat.id == ui.selectedCategory) Icon(Icons.Filled.Check, contentDescription = "Selected") },
                    onClick = { vm.selectCategory(cat.id); open = false },
                )
            }
        }
    }
}

@Composable
private fun CooldownLine(ui: GateUi) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val total = (ui.quiz.cooldownMinutes * 60_000L).coerceAtLeast(ui.cooldownMillis)
        Text("Try again in ${formatDuration(ui.cooldownMillis)}", style = MaterialTheme.typography.titleMedium)
        LinearProgressIndicator(
            progress = { 1f - ui.cooldownMillis.toFloat() / total },
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            drawStopIndicator = {},
            modifier = Modifier.fillMaxWidth(0.6f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EmergencySheet(ui: GateUi, vm: GateViewModel, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Emergency access", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(
                "${QuizEngine.EMERGENCY_MINUTES} minutes without a quiz. Once a day.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (ui.emergencyAvailable) {
                HoldButton(
                    text = "Hold for 5 seconds to open",
                    holdMillis = GateActivity.EMERGENCY_HOLD_MS,
                    onComplete = vm::emergencyUnlock,
                )
            } else {
                Text(
                    "Used today. Back tomorrow.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)) { Text("Cancel") }
        }
    }
}
