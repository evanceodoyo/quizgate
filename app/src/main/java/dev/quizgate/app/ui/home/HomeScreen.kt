package dev.quizgate.app.ui.home

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.outlined.SystemUpdate
import dev.quizgate.app.BuildConfig
import dev.quizgate.app.feed.FeedSync
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import dev.quizgate.app.data.AnswerCount
import dev.quizgate.app.data.EventCount
import dev.quizgate.app.data.GateEventEntity
import dev.quizgate.app.quiz.QuizPurpose
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.quizgate.app.AppContainer
import dev.quizgate.app.block.GateAccessibilityService
import dev.quizgate.app.block.Permissions
import dev.quizgate.app.block.UsagePollingService
import dev.quizgate.app.data.ChangeOutcome
import dev.quizgate.app.data.GrantEntity
import dev.quizgate.app.data.QuizSessionEntity
import dev.quizgate.app.quiz.QuizEngine
import dev.quizgate.app.quiz.QuizSettings
import dev.quizgate.app.ui.common.AppIcon
import dev.quizgate.app.ui.common.GroupBlock
import dev.quizgate.app.ui.common.LeadingIcon
import dev.quizgate.app.ui.common.ListGroup
import dev.quizgate.app.ui.common.ListRow
import dev.quizgate.app.ui.common.PrimaryButton
import dev.quizgate.app.ui.common.RowDivider
import dev.quizgate.app.ui.common.SectionHeader
import dev.quizgate.app.ui.common.containerViewModel
import dev.quizgate.app.ui.common.rowClick
import dev.quizgate.app.ui.common.formatDuration
import dev.quizgate.app.ui.theme.LocalFeedback
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ActiveUnlock(
    val packageName: String,
    val label: String,
    val emergency: Boolean,
    val remainingMillis: Long,
    val totalMillis: Long,
)

data class HomeUi(
    val loaded: Boolean = false,
    val protectionOn: Boolean = true,
    val running: Boolean = true,
    val accessibilityEnabled: Boolean = true,
    val useFallback: Boolean = false,
    val error: String? = null,
    val locked: List<String> = emptyList(),
    val firstLockedLabel: String = "",
    val unlocks: List<ActiveUnlock> = emptyList(),
    /** Times a locked app was blocked today. */
    val blockedToday: Int = 0,
    /** Times the user left the lock screen without unlocking. */
    val walkedAwayToday: Int = 0,
    val answeredToday: Int = 0,
    val correctToday: Int = 0,
    /** Days in a row with a finished quiz, practice included. */
    val streak: Int = 0,
    val mistakes: Int = 0,
    /** A newer release and its page, when one was found. */
    val newVersion: String? = null,
    val newVersionUrl: String? = null,
    val usingFallback: Boolean = false,
)

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    private val tick = MutableStateFlow(0L)
    private val accessibility = MutableStateFlow(Permissions.accessibilityEnabled(c.app))
    private val since = c.startOfToday()

    private val activity = combine(
        c.db.events().observeSince(since),
        c.db.sessions().observeAnsweredSince(since),
        c.db.sessions().observeResults(),
        c.db.stats().observeMistakeCount(),
    ) { events, answers, results, mistakes -> Activity(events, answers, results, mistakes) }

    private val base = combine(
        c.settings.settings,
        c.db.lockedApps().observeAll(),
        c.db.grants().observeAll(),
        activity,
        tick,
    ) { s, locked, grants, act, _ ->
        Base(s.protectionOn, s.useFallback, locked.map { it.packageName }, grants, act, s.quiz, s.newVersion, s.newVersionUrl)
    }

    val ui: StateFlow<HomeUi> = combine(
        base,
        accessibility,
        GateAccessibilityService.connected,
        UsagePollingService.running,
        c.blockController.error,
    ) { b, a11yEnabled, a11y, polling, error ->
        val zone = ZoneId.systemDefault()
        val days = b.act.results.map { Instant.ofEpochMilli(it.finishedAt).atZone(zone).toLocalDate() }.toSet()
        val now = c.clock.elapsedMillis()
        val boot = c.clock.bootCount()
        HomeUi(
            loaded = true,
            protectionOn = b.protectionOn,
            // Enabled but not yet bound happens for a moment after the app starts; don't flash a warning.
            running = b.protectionOn && error == null && (a11y || a11yEnabled || (b.useFallback && polling)),
            usingFallback = !a11y && b.useFallback && polling,
            accessibilityEnabled = a11yEnabled,
            useFallback = b.useFallback,
            error = error,
            locked = b.locked,
            firstLockedLabel = b.locked.firstOrNull()?.let { c.apps.label(it) } ?: "",
            unlocks = b.grants
                .filter { it.bootCount == boot && it.expiresElapsed > now }
                .map {
                    val emergency = it.kind == GrantEntity.EMERGENCY
                    val total = (if (emergency) QuizEngine.EMERGENCY_MINUTES else b.quiz.unlockMinutes) * 60_000L
                    ActiveUnlock(it.packageName, c.apps.label(it.packageName), emergency, it.expiresElapsed - now, total)
                }
                .sortedBy { it.remainingMillis },
            blockedToday = b.act.events.filter { it.kind == GateEventEntity.SHOWN }.sumOf { it.count },
            walkedAwayToday = b.act.events.filter { it.kind == GateEventEntity.LEFT }.sumOf { it.count },
            answeredToday = b.act.answers.answered,
            correctToday = b.act.answers.correct,
            streak = QuizEngine.streak(days, c.clock.today()),
            mistakes = b.act.mistakes,
            newVersion = b.newVersion?.takeIf { FeedSync.isNewer(it, BuildConfig.VERSION_NAME) },
            newVersionUrl = b.newVersionUrl,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUi())

    init {
        viewModelScope.launch {
            while (isActive) {
                delay(1_000)
                tick.value = tick.value + 1
            }
        }
    }

    fun refresh() {
        accessibility.value = Permissions.accessibilityEnabled(c.app)
        viewModelScope.launch { UsagePollingService.startIfWanted(c.app) }
    }

    fun relock(packageName: String) = c.blockController.relock(packageName)

    private data class Activity(
        val events: List<EventCount>,
        val answers: AnswerCount,
        val results: List<dev.quizgate.app.data.DayResult>,
        val mistakes: Int,
    )

    private data class Base(
        val protectionOn: Boolean,
        val useFallback: Boolean,
        val locked: List<String>,
        val grants: List<GrantEntity>,
        val act: Activity,
        val quiz: QuizSettings,
        val newVersion: String?,
        val newVersionUrl: String?,
    )
}

@Composable
fun HomeScreen(
    onManageApps: () -> Unit,
    onOpenSettings: () -> Unit,
    onTurnOn: () -> Unit,
    onPractice: (QuizPurpose.Practice) -> Unit,
) {
    val vm = containerViewModel { HomeViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    if (!ui.loaded) return
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
        if (ui.running) StatusLine(ui) else ProblemGroup(ui, onTurnOn, onOpenSettings)
        val version = ui.newVersion
        val url = ui.newVersionUrl
        if (version != null && url != null) UpdateRow(version, url)

        TodayCard(ui)

        if (ui.unlocks.isNotEmpty()) {
            SectionHeader("Unlocked now")
            ListGroup {
                ui.unlocks.forEachIndexed { i, u ->
                    if (i > 0) RowDivider()
                    UnlockRow(u, onLock = { vm.relock(u.packageName) })
                }
            }
        }

        SectionHeader("Locked apps")
        ListGroup {
            if (ui.locked.isEmpty()) {
                ListRow(
                    "Choose apps to lock",
                    leading = { LeadingIcon(Icons.Outlined.Lock) },
                    trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    onClick = onManageApps,
                )
            } else {
                LockedAppsRow(ui.locked, ui.firstLockedLabel, onManageApps)
            }
        }

        SectionHeader("Learn")
        ListGroup {
            if (ui.mistakes > 0) {
                ListRow(
                    "Review ${ui.mistakes} ${if (ui.mistakes == 1) "mistake" else "mistakes"}",
                    leading = { LeadingIcon(Icons.Outlined.Replay) },
                    trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    onClick = { onPractice(QuizPurpose.Practice(mistakesOnly = true)) },
                )
                RowDivider()
            }
            ListRow(
                "Practise",
                leading = { LeadingIcon(Icons.Outlined.School) },
                trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                onClick = { onPractice(QuizPurpose.Practice()) },
            )
        }
    }
}

@Composable
private fun UpdateRow(version: String, url: String) {
    val context = LocalContext.current
    ListGroup(Modifier.padding(bottom = 8.dp)) {
        ListRow(
            "QuizGate $version is available",
            leading = { LeadingIcon(Icons.Outlined.SystemUpdate) },
            trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
            onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
        )
    }
}

@Composable
private fun StatusLine(ui: HomeUi) {
    val fb = LocalFeedback.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = fb.rightStrong, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            buildString {
                append("Protection is on")
                when (ui.locked.size) {
                    0 -> Unit
                    1 -> append(" for 1 app")
                    else -> append(" for ${ui.locked.size} apps")
                }
                if (ui.usingFallback) append(" · fallback detector")
            },
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TodayCard(ui: HomeUi) {
    ListGroup(Modifier.padding(top = 8.dp)) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Today", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                when {
                    ui.blockedToday == 0 -> "No locked apps opened yet"
                    ui.walkedAwayToday == 0 -> "Locked apps opened ${times(ui.blockedToday)}"
                    else -> "You walked away ${times(ui.walkedAwayToday)}"
                },
                style = MaterialTheme.typography.headlineSmall,
            )
            if (ui.walkedAwayToday > 0) {
                Text(
                    "Out of ${ui.blockedToday} ${if (ui.blockedToday == 1) "open" else "opens"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical = 14.dp)) {
            Stat("Answered", "${ui.answeredToday}", Modifier.weight(1f))
            VerticalDivider(Modifier.fillMaxHeight(), color = MaterialTheme.colorScheme.outlineVariant)
            Stat("Right", if (ui.answeredToday == 0) "–" else "${ui.correctToday * 100 / ui.answeredToday}%", Modifier.weight(1f))
            VerticalDivider(Modifier.fillMaxHeight(), color = MaterialTheme.colorScheme.outlineVariant)
            Stat("Day streak", "${ui.streak}", Modifier.weight(1f))
        }
    }
}

private fun times(n: Int) = if (n == 1) "1 time" else "$n times"

@Composable
private fun LockedAppsRow(locked: List<String>, label: String, onManage: () -> Unit) {
    val shown = locked.take(5)
    Row(
        Modifier
            .fillMaxWidth()
            .rowClick(onManage)
            .semantics(mergeDescendants = true) { contentDescription = "${locked.size} locked apps. Manage" }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            shown.forEach { AppIcon(it, size = 36.dp) }
            if (locked.size == 1) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
            }
            if (locked.size > shown.size) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) { Text("+${locked.size - shown.size}", style = MaterialTheme.typography.labelMedium) }
            }
        }
        Text("Manage", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ProblemGroup(ui: HomeUi, onTurnOn: () -> Unit, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    ListGroup(Modifier.padding(top = 8.dp)) {
        ListRow(
            if (!ui.protectionOn) "Protection is off" else "Protection isn't running",
            supporting = when {
                !ui.protectionOn -> "Locked apps open without a quiz."
                ui.error != null -> "Couldn't read its data, so apps are open."
                ui.useFallback -> "The fallback detector has stopped."
                else -> "The accessibility service is off."
            },
            leading = {
                LeadingIcon(
                    Icons.Outlined.ErrorOutline,
                    container = MaterialTheme.colorScheme.errorContainer,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
        )
        Row(
            Modifier.fillMaxWidth().padding(start = 72.dp, end = 16.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                !ui.protectionOn -> Button(onClick = onTurnOn) { Text("Turn on") }
                ui.error != null -> Unit
                else -> {
                    Button(onClick = {
                        context.startActivity(
                            if (ui.useFallback) Permissions.usageAccessSettings() else Permissions.accessibilitySettings()
                        )
                    }) { Text("Fix") }
                    OutlinedButton(onClick = { runCatching { context.startActivity(Permissions.batterySettings()) } }) {
                        Text("Battery")
                    }
                    TextButton(onClick = onOpenSettings) { Text("Help") }
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier.semantics(mergeDescendants = true) { contentDescription = "$label: $value" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = MaterialTheme.typography.titleLarge)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
private fun UnlockRow(u: ActiveUnlock, onLock: () -> Unit) {
    Column(Modifier.padding(bottom = 14.dp)) {
        ListRow(
            u.label,
            supporting = (if (u.emergency) "Emergency · " else "") + "${formatDuration(u.remainingMillis)} left",
            leading = { AppIcon(u.packageName, size = 40.dp) },
            trailing = { TextButton(onClick = onLock) { Text("Lock now") } },
        )
        LinearProgressIndicator(
            progress = { (u.remainingMillis.toFloat() / u.totalMillis.coerceAtLeast(1)).coerceIn(0f, 1f) },
            color = if (u.emergency) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            drawStopIndicator = {},
            modifier = Modifier.fillMaxWidth().padding(start = 72.dp, end = 16.dp),
        )
    }
}
