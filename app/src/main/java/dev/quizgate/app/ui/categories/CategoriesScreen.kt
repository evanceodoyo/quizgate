package dev.quizgate.app.ui.categories

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.quizgate.app.AppContainer
import dev.quizgate.app.data.CategoryEntity
import dev.quizgate.app.data.ChangeOutcome
import dev.quizgate.app.data.TopicStatsRow
import dev.quizgate.app.ui.common.LeadingIcon
import dev.quizgate.app.ui.common.ListGroup
import dev.quizgate.app.ui.common.ListRow
import dev.quizgate.app.ui.common.RowDivider
import dev.quizgate.app.ui.common.SectionHeader
import dev.quizgate.app.ui.common.SwitchRow
import dev.quizgate.app.ui.common.containerViewModel
import dev.quizgate.app.ui.theme.GENERAL_CATEGORIES
import dev.quizgate.app.ui.theme.PROGRAMMING_CATEGORIES
import dev.quizgate.app.ui.theme.categoryIcon
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CategoryRow(
    val category: CategoryEntity,
    val total: Int,
    val seen: Int,
    val answers: Int,
    val correct: Int,
    val topics: List<TopicStatsRow>,
)

class CategoriesViewModel(private val c: AppContainer) : ViewModel() {
    val rows: StateFlow<List<CategoryRow>> =
        combine(c.db.categories().observeAll(), c.db.questions().observeTopicStats()) { cats, topics ->
            cats.map { cat ->
                val t = topics.filter { it.categoryId == cat.id }
                CategoryRow(cat, t.sumOf { it.total }, t.sumOf { it.seen }, t.sumOf { it.answers }, t.sumOf { it.correct }, t)
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun setEnabled(id: String, enabled: Boolean) = c.rules.setCategoryEnabled(id, enabled)
}

private fun accuracy(correct: Int, answers: Int) = if (answers == 0) "" else " · ${correct * 100 / answers}% right"

/** The category list. [showHeader] adds the explanation line at the top. */
@Composable
fun CategoriesScreen(
    onOutcome: (ChangeOutcome) -> Unit,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    top: @Composable ColumnScope.() -> Unit = {},
) {
    val vm = containerViewModel { CategoriesViewModel(it) }
    val rows by vm.rows.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(setOf<String>()) }
    val toggle: (CategoryRow, Boolean) -> Unit = { row, on -> scope.launch { onOutcome(vm.setEnabled(row.category.id, on)) } }
    val expand: (String) -> Unit = { id -> expanded = if (id in expanded) expanded - id else expanded + id }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
        top()
        if (showHeader) {
            Text(
                "The lock screen quiz uses topics that are on.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp),
            )
        }
        val (general, rest) = rows.partition { it.category.id in GENERAL_CATEGORIES }
        val (programming, imported) = rest.partition { it.category.id in PROGRAMMING_CATEGORIES }
        Group("General knowledge", general, expanded, toggle, expand)
        Group("Programming", programming, expanded, toggle, expand)
        Group("Imported", imported, expanded, toggle, expand)
    }
}

@Composable
private fun Group(
    title: String,
    rows: List<CategoryRow>,
    expanded: Set<String>,
    toggle: (CategoryRow, Boolean) -> Unit,
    expand: (String) -> Unit,
) {
    if (rows.isEmpty()) return
    SectionHeader(title)
    ListGroup {
        rows.forEachIndexed { i, row ->
            if (i > 0) RowDivider()
            CategoryItem(row, row.category.id in expanded, { toggle(row, it) }, { expand(row.category.id) })
        }
    }
}

@Composable
private fun CategoryItem(row: CategoryRow, open: Boolean, onToggle: (Boolean) -> Unit, onExpand: () -> Unit) {
    SwitchRow(
        title = row.category.name,
        subtitle = "${row.seen} of ${row.total} seen${accuracy(row.correct, row.answers)}",
        checked = row.category.enabled,
        onCheckedChange = onToggle,
        leading = { LeadingIcon(categoryIcon(row.category.id)) },
    )
    if (row.topics.size > 1) {
        ListRow(
            "${row.topics.size} topics",
            modifier = Modifier.padding(start = 56.dp).semantics { stateDescription = if (open) "Expanded" else "Collapsed" },
            trailing = {
                Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null)
            },
            onClick = onExpand,
        )
        AnimatedVisibility(open) {
            Column(
                Modifier.padding(start = 72.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                row.topics.forEach { t ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t.topic, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(
                                "${t.seen}/${t.total}${accuracy(t.correct, t.answers)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { if (t.total == 0) 0f else t.seen.toFloat() / t.total },
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            drawStopIndicator = {},
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}
