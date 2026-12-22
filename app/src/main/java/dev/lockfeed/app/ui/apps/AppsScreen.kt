package dev.lockfeed.app.ui.apps

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.lockfeed.app.AppContainer
import dev.lockfeed.app.data.ChangeOutcome
import dev.lockfeed.app.data.InstalledApp
import dev.lockfeed.app.ui.common.AppIcon
import dev.lockfeed.app.ui.common.SwitchRow
import dev.lockfeed.app.ui.common.containerViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AppRow(val app: InstalledApp, val locked: Boolean)

data class AppsUi(val loading: Boolean = true, val query: String = "", val rows: List<AppRow> = emptyList())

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
            .sortedWith(compareByDescending<AppRow> { it.app.packageName in lockedAtLoad }.thenBy { it.app.label.lowercase() })
        AppsUi(loading = false, query = q, rows = rows)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppsUi())

    init {
        viewModelScope.launch {
            val apps = c.apps.lockableApps()
            lockedAtLoad = c.db.lockedApps().all().map { it.packageName }.toSet()
            installed.value = apps
        }
    }

    fun setQuery(q: String) {
        query.value = q
    }

    suspend fun toggle(row: AppRow, lock: Boolean): ChangeOutcome =
        if (lock) c.rules.addLock(row.app.packageName) else c.rules.removeLock(row.app.packageName, row.app.label)
}

@Composable
fun AppsScreen(onOutcome: (ChangeOutcome) -> Unit, modifier: Modifier = Modifier) {
    val vm = containerViewModel { AppsViewModel(it) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    Column(modifier.fillMaxSize()) {
        OutlinedTextField(
            value = ui.query,
            onValueChange = vm::setQuery,
            label = { Text("Search apps") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        if (ui.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(ui.rows, key = { it.app.packageName }) { row ->
                    SwitchRow(
                        title = row.app.label,
                        checked = row.locked,
                        onCheckedChange = { lock -> scope.launch { onOutcome(vm.toggle(row, lock)) } },
                        subtitle = if (row.locked) "Locked" else null,
                        leading = { AppIcon(row.app.packageName) },
                    )
                }
            }
        }
    }
}
