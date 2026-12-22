package dev.lockfeed.app.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.lockfeed.app.data.ChangeOutcome
import dev.lockfeed.app.ui.apps.AppsScreen
import dev.lockfeed.app.ui.categories.CategoriesScreen
import dev.lockfeed.app.ui.settings.PermissionPanel

/** Welcome, permission steps, app picker and category picker. */
@Composable
fun OnboardingScreen(onOutcome: (ChangeOutcome) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = step > 0) { step-- }
    val titles = listOf("Welcome to LockFeed", "Let LockFeed see which app opens", "Choose apps to lock", "Choose categories")
    Column(modifier.fillMaxSize()) {
        Text(
            titles[step],
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(16.dp).semantics { heading() },
        )
        Text(
            "Step ${step + 1} of ${titles.size}",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Column(Modifier.weight(1f)) {
            when (step) {
                0 -> Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                    Text(
                        "LockFeed puts a short quiz in front of the apps that distract you. When you open a locked " +
                            "app, answer 5 multiple-choice questions on C, algorithms, system design or general " +
                            "knowledge; get 4 right and the app opens for 15 minutes. Miss too many and you wait a " +
                            "couple of minutes before trying again. Everything stays on this phone: LockFeed has no " +
                            "internet access, no accounts and no tracking.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                1 -> PermissionPanel(Modifier.verticalScroll(rememberScrollState()).padding(16.dp))
                2 -> AppsScreen(onOutcome)
                else -> CategoriesScreen(onOutcome)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End),
        ) {
            if (step > 0) {
                TextButton(onClick = { step-- }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Back") }
            }
            Button(
                onClick = { if (step < titles.lastIndex) step++ else onDone() },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(if (step < titles.lastIndex) "Next" else "Finish") }
        }
    }
}
