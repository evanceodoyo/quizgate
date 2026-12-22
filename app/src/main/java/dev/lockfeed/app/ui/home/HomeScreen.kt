package dev.lockfeed.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.lockfeed.app.AppContainer
import dev.lockfeed.app.block.GateAccessibilityService
import dev.lockfeed.app.block.Permissions
import dev.lockfeed.app.block.UsagePollingService
import dev.lockfeed.app.data.ChangeOutcome
import dev.lockfeed.app.data.GrantEntity
import dev.lockfeed.app.data.QuizSessionEntity
import dev.lockfeed.app.quiz.QuizEngine
import dev.lockfeed.app.ui.common.AppIcon
import dev.lockfeed.app.ui.common.SectionCard
import dev.lockfeed.app.ui.common.containerViewModel
import dev.lockfeed.app.ui.common.formatDuration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ActiveUnlock(val packageName: String, val label: String, val emergency: Boolean, val remainingMillis: Long)

data class HomeUi(
    val protectionOn: Boolean = true,
    val running: Boolean = true,
    val accessibilityEnabled: Boolean = true,
    val useFallback: Boolean = false,
    val error: String? = null,
    val lockedCount: Int = 0,
    val streak: Int = 0,
    val unlocks: List<ActiveUnlock> = emptyList(),
    val passesToday: Int = 0,
    val failsToday: Int = 0,
)

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    private val tick = MutableStateFlow(0L)
    private val accessibility = MutableStateFlow(Permissions.accessibilityEnabled(c.app))

    private val base = combine(
        c.settings.settings,
        c.db.lockedApps().observeAll(),
        c.db.grants().observeAll(),
        c.db.sessions().observeResults(),
        tick,
    ) { s, locked, grants, results, _ -> Base(s.protectionOn, s.useFallback, locked.size, grants, results) }

    val ui: StateFlow<HomeUi> = combine(
        base,
        accessibility,
        GateAccessibilityService.connected,
        UsagePollingService.running,
        c.blockController.error,
    ) { b, a11yEnabled, a11y, polling, error ->
        val zone = ZoneId.systemDefault()
        val today = c.clock.today()
        val days = b.results.map { Instant.ofEpochMilli(it.finishedAt).atZone(zone).toLocalDate() to it.status }
        val now = c.clock.elapsedMillis()
        val boot = c.clock.bootCount()
        HomeUi(
            protectionOn = b.protectionOn,
            running = b.protectionOn && error == null && (a11y || (b.useFallback && polling)),
            accessibilityEnabled = a11yEnabled,
            useFallback = b.useFallback,
            error = error,
            lockedCount = b.lockedCount,
            streak = QuizEngine.streak(days.filter { it.second == QuizSessionEntity.PASSED }.map { it.first }.toSet(), today),
            unlocks = b.grants
                .filter { it.bootCount == boot && it.expiresElapsed > now }
                .map { ActiveUnlock(it.packageName, c.apps.label(it.packageName), it.kind == GrantEntity.EMERGENCY, it.expiresElapsed - now) }
                .sortedBy { it.remainingMillis },
            passesToday = days.count { it.first == today && it.second == QuizSessionEntity.PASSED },
            failsToday = days.count { it.first == today && it.second == QuizSessionEntity.FAILED },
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

    suspend fun turnProtectionOn(): ChangeOutcome = c.rules.setProtection(true).also { refresh() }

    private data class Base(
        val protectionOn: Boolean,
        val useFallback: Boolean,
        val lockedCount: Int,
        val grants: List<GrantEntity>,
        val results: List<dev.lockfeed.app.data.DayResult>,
    )
}

@Composable
fun HomeScreen(onOpenApps: () -> Unit, onOpenSettings: () -> Unit, onTurnOn: () -> Unit) {
    val vm = containerViewModel { HomeViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (!ui.running) {
            SectionCard(error = true) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Warning, contentDescription = null)
                    Text(
                        if (!ui.protectionOn) "Protection is off" else "Protection is not running",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 8.dp).semantics { heading() },
                    )
                }
                when {
                    !ui.protectionOn -> {
                        Text("Locked apps open without a quiz.")
                        Button(onClick = onTurnOn, modifier = Modifier.heightIn(min = 48.dp)) { Text("Turn protection on") }
                    }
                    ui.error != null -> Text("LockFeed hit an error reading its data, so apps are allowed: ${ui.error}")
                    else -> {
                        Text(
                            if (ui.useFallback) "The fallback detector is not running. Check its permissions in Settings."
                            else "The LockFeed accessibility service is off. Locked apps open without a quiz."
                        )
                        Text(
                            "If it keeps turning off, exempt LockFeed from battery limits.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    context.startActivity(
                                        if (ui.useFallback) Permissions.usageAccessSettings() else Permissions.accessibilitySettings()
                                    )
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("Open setting") }
                            OutlinedButton(
                                onClick = { runCatching { context.startActivity(Permissions.batterySettings()) }.onFailure { } },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("Battery") }
                        }
                    }
                }
            }
        } else {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        "Protection is on",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 8.dp).semantics { heading() },
                    )
                }
                Text(if (ui.useFallback && !GateAccessibilityService.connected.value) "Using the fallback detector." else "Using the accessibility service.")
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            Stat("Locked apps", ui.lockedCount.toString(), Modifier.weight(1f))
            Stat("Streak", "${ui.streak} ${if (ui.streak == 1) "day" else "days"}", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            Stat("Passed today", ui.passesToday.toString(), Modifier.weight(1f))
            Stat("Failed today", ui.failsToday.toString(), Modifier.weight(1f))
        }

        SectionCard {
            Text("Active unlocks", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            if (ui.unlocks.isEmpty()) {
                Text("None. Every locked app needs a quiz.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ui.unlocks.forEach { u ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(u.packageName, size = 32.dp)
                    Text(
                        u.label + if (u.emergency) " (emergency)" else "",
                        modifier = Modifier.weight(1f).padding(start = 12.dp),
                    )
                    Text(formatDuration(u.remainingMillis) + " left")
                }
            }
        }
        if (ui.lockedCount == 0) {
            OutlinedButton(onClick = onOpenApps, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Choose apps to lock")
            }
        }
        if (!ui.running && ui.protectionOn) {
            OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Permission status")
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    SectionCard(modifier) {
        Text(value, style = MaterialTheme.typography.headlineMedium)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

