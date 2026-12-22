package dev.lockfeed.app.gate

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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.lockfeed.app.LockFeedApp
import dev.lockfeed.app.quiz.QuizEngine
import dev.lockfeed.app.ui.common.AppIcon
import dev.lockfeed.app.ui.common.formatDuration
import dev.lockfeed.app.ui.quiz.QuizFlow
import dev.lockfeed.app.ui.theme.LockFeedTheme

/**
 * Covers a locked app. It is an activity rather than an overlay, so Back, rotation, large text and
 * TalkBack work normally. Leaving it always goes Home, never to the locked app.
 */
class GateActivity : ComponentActivity() {
    private val container get() = (application as LockFeedApp).container
    private val vm: GateViewModel by viewModels { viewModelFactory { initializer { GateViewModel(container) } } }
    private var focusRequest: AudioFocusRequest? = null
    private var revealing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        readTarget(intent)
        requestAudioFocus()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave(sendHome = true)
        })
        setContent {
            LockFeedTheme {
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
        vm.setTarget(pkg)
    }

    private fun leave(sendHome: Boolean) {
        val pkg = vm.ui.value.packageName
        if (pkg.isNotEmpty()) container.blockController.recordHomeExit(pkg)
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
            header = { AppHeader(ui, compact = true) },
            resultActions = { quiz ->
                if (quiz.passed) {
                    Button(onClick = vm::openApp, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Open ${ui.appLabel}")
                    }
                } else {
                    CooldownPanel(ui, vm, onLeave)
                }
            },
        )
    }
}

@Composable
private fun AppHeader(ui: GateUi, compact: Boolean) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (compact) Alignment.Start else Alignment.CenterHorizontally,
    ) {
        if (!compact) AppIcon(ui.packageName, size = 72.dp)
        Text(
            if (compact) ui.appLabel else "${ui.appLabel} is locked",
            style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.headlineSmall,
            textAlign = if (compact) TextAlign.Start else TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GateStart(ui: GateUi, vm: GateViewModel, onLeave: () -> Unit, modifier: Modifier) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppHeader(ui, compact = false)
        val open = ui.openQuiz
        when {
            ui.loading -> Unit
            open != null -> {
                Text(
                    "You have a quiz in progress, at question ${open.answeredCount + 1} of ${open.items.size}. " +
                        "Finishing it unlocks ${ui.appLabel}.",
                    textAlign = TextAlign.Center,
                )
                Button(onClick = vm::start, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Resume quiz")
                }
            }
            ui.cooldownMillis > 0 -> CooldownPanel(ui, vm, onLeave, showEmergency = false)
            else -> {
                Text("Answer the quiz to open it.", textAlign = TextAlign.Center)
                Text("Category", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    FilterChip(
                        selected = ui.selectedCategory == null,
                        onClick = { vm.selectCategory(null) },
                        label = { Text("Mixed") },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                    ui.categories.forEach { cat ->
                        FilterChip(
                            selected = ui.selectedCategory == cat.id,
                            onClick = { vm.selectCategory(cat.id) },
                            label = { Text(cat.name) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
                Button(onClick = vm::start, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Start")
                }
            }
        }
        ui.message?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
        EmergencyPanel(ui, vm)
        TextButton(onClick = onLeave, modifier = Modifier.heightIn(min = 48.dp)) { Text("Go to home screen") }
    }
}

@Composable
private fun CooldownPanel(ui: GateUi, vm: GateViewModel, onLeave: () -> Unit, showEmergency: Boolean = true) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (ui.cooldownMillis > 0) {
            Text("Try again in", style = MaterialTheme.typography.titleMedium)
            Text(formatDuration(ui.cooldownMillis), style = MaterialTheme.typography.displayMedium)
        } else {
            Button(onClick = vm::backToStart, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Try again")
            }
        }
        if (showEmergency) {
            EmergencyPanel(ui, vm)
            TextButton(onClick = onLeave, modifier = Modifier.heightIn(min = 48.dp)) { Text("Go to home screen") }
        }
    }
}

@Composable
private fun EmergencyPanel(ui: GateUi, vm: GateViewModel) {
    if (ui.loading) return
    if (ui.emergencyAvailable) {
        HoldButton(
            text = "Emergency unlock (${QuizEngine.EMERGENCY_MINUTES} min, once a day)",
            holdMillis = GateActivity.EMERGENCY_HOLD_MS,
            onComplete = vm::emergencyUnlock,
        )
    } else {
        Text(
            "Emergency unlock used today. It's available again tomorrow.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
