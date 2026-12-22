package dev.quizgate.app.ui.apps

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.quizgate.app.AppContainer
import dev.quizgate.app.data.ChangeOutcome
import dev.quizgate.app.data.InstalledApp
import dev.quizgate.app.ui.common.AppIcon
import dev.quizgate.app.ui.common.SectionHeader
import dev.quizgate.app.ui.common.SwitchRow
import dev.quizgate.app.ui.common.containerViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Feed, video and social apps people most often want to open less. */
private val SUGGESTED = setOf(
    "com.instagram.android", "com.instagram.barcelona", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
    "com.google.android.youtube", "com.facebook.katana", "com.facebook.lite", "com.twitter.android",
    "com.snapchat.android", "com.reddit.frontpage", "com.netflix.mediaclient", "com.pinterest",
    "tv.twitch.android.app", "com.linkedin.android", "com.discord", "com.tumblr", "com.bereal.ft",
    "com.vanced.android.youtube", "app.revanced.android.youtube", "com.amazon.avod.thirdpartyclient",
)

data class AppRow(val app: InstalledApp, val locked: Boolean)

data class AppsUi(
    val loading: Boolean = true,
    val query: String = "",
    /** Apps that were locked when the screen opened, then the rest; the split doesn't move while it's open. */
    val pinned: List<AppRow> = emptyList(),
    val rows: List<AppRow> = emptyList(),
    /** Well-known feed and video apps that are installed and weren't locked when the screen opened. */
    val suggested: List<AppRow> = emptyList(),
    val lockedCount: Int = 0,
)

class AppsViewModel(private val c: AppContainer) : ViewModel() {
    private val installed = MutableStateFlow<List<InstalledApp>?>(null)
    private val query = MutableStateFlow("")
    /** The order is frozen while the screen is open, so rows don't jump when toggled. */
    private var lockedAtLoad: Set<String> = emptySet()

    val ui: StateFlow<AppsUi> = combine(installed, query, c.db.lockedApps().observeAll()) { apps, q, locked ->
        if (apps == null) return@combine AppsUi(query = q)
        val lockedSet = locked.map { it.packageName }.toSet()
        val rows = apps
            .filter { q.isBlank() || it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true) }
            .map { AppRow(it, it.packageName in lockedSet) }
            .sortedBy { it.app.label.lowercase() }
        val (pinned, rest) = rows.partition { it.app.packageName in lockedAtLoad }
        val (suggested, others) = if (q.isBlank()) rest.partition { it.app.packageName in SUGGESTED } else emptyList<AppRow>() to rest
        AppsUi(loading = false, query = q, pinned = pinned, rows = others, suggested = suggested, lockedCount = lockedSet.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppsUi())

    init {
        viewModelScope.launch {
            lockedAtLoad = c.db.lockedApps().all().map { it.packageName }.toSet()
            c.apps.cached?.let { installed.value = it }
            installed.value = c.apps.lockableApps()
        }
    }

    fun setQuery(q: String) {
        query.value = q
    }

    suspend fun toggle(row: AppRow, lock: Boolean): ChangeOutcome =
        if (lock) c.rules.addLock(row.app.packageName) else c.rules.removeLock(row.app.packageName, row.app.label)
}


/** The app picker. [showHeader] is kept for onboarding, which has its own title. */
@Composable
fun AppsScreen(onOutcome: (ChangeOutcome) -> Unit, modifier: Modifier = Modifier, showHeader: Boolean = true) {
    val vm = containerViewModel { AppsViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val toggle: (AppRow, Boolean) -> Unit = { row, lock -> scope.launch { onOutcome(vm.toggle(row, lock)) } }
    Column(modifier.fillMaxSize()) {
        TextField(
            value = ui.query,
            onValueChange = vm::setQuery,
            placeholder = { Text("Search apps") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (ui.query.isNotEmpty()) {
                    IconButton(onClick = { vm.setQuery("") }) { Icon(Icons.Filled.Clear, contentDescription = "Clear search") }
                }
            },
            singleLine = true,
            shape = CircleShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        if (ui.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                section("Locked", ui.pinned, toggle)
                section("Suggested", ui.suggested, toggle)
                section(if (ui.pinned.isEmpty() && ui.suggested.isEmpty()) "Apps" else "All other apps", ui.rows, toggle)
                if (ui.pinned.isEmpty() && ui.rows.isEmpty()) {
                    item {
                        Text(
                            "No apps match \"${ui.query}\".",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun LazyListScope.section(title: String, rows: List<AppRow>, toggle: (AppRow, Boolean) -> Unit) {
    if (rows.isEmpty()) return
    item(key = "h-$title") { SectionHeader(title, Modifier.padding(horizontal = 16.dp)) }
    items(rows, key = { it.app.packageName }) { row ->
        SwitchRow(
            title = row.app.label,
            checked = row.locked,
            onCheckedChange = { toggle(row, it) },
            leading = { AppIcon(row.app.packageName, size = 40.dp) },
        )
    }
}
