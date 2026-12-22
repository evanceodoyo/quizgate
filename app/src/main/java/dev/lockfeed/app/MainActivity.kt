package dev.lockfeed.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.lockfeed.app.data.ChangeOutcome
import dev.lockfeed.app.ui.apps.AppsScreen
import dev.lockfeed.app.ui.categories.CategoriesScreen
import dev.lockfeed.app.ui.home.HomeScreen
import dev.lockfeed.app.ui.onboarding.OnboardingScreen
import dev.lockfeed.app.ui.quiz.ChangeQuizScreen
import dev.lockfeed.app.ui.settings.SettingsScreen
import dev.lockfeed.app.ui.theme.LockFeedTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as LockFeedApp).container
        setContent {
            LockFeedTheme {
                val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)
                val s = settings ?: return@LockFeedTheme
                LockFeedRoot(container, onboardingDone = s.onboardingDone)
            }
        }
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab("home", "Home", Icons.Filled.Home),
    Tab("apps", "Locked apps", Icons.Filled.Lock),
    Tab("categories", "Categories", Icons.Filled.Star),
    Tab("settings", "Settings", Icons.Filled.Settings),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LockFeedRoot(container: AppContainer, onboardingDone: Boolean) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route

    val onOutcome: (ChangeOutcome) -> Unit = { outcome ->
        when (outcome) {
            ChangeOutcome.Applied -> Unit
            is ChangeOutcome.Refused -> scope.launch { snackbar.showSnackbar(outcome.message) }
            is ChangeOutcome.NeedsQuiz -> {
                container.quizRequest.value = dev.lockfeed.app.quiz.QuizPurpose.Change(outcome.change)
                nav.navigate("quiz") { launchSingleTop = true }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (onboardingDone) {
                TopAppBar(title = { Text(TABS.firstOrNull { it.route == route }?.label?.takeIf { route != "home" } ?: "LockFeed") })
            }
        },
        bottomBar = {
            if (onboardingDone && route != "quiz") {
                NavigationBar {
                    TABS.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (!onboardingDone) {
                OnboardingScreen(
                    onOutcome = onOutcome,
                    onDone = { scope.launch { container.settings.setOnboardingDone() } },
                )
            } else {
                NavHost(nav, startDestination = "home") {
                    composable("home") {
                        HomeScreen(
                            onOpenApps = { nav.navigate("apps") },
                            onOpenSettings = { nav.navigate("settings") },
                            onTurnOn = { scope.launch { onOutcome(container.rules.setProtection(true)) } },
                        )
                    }
                    composable("apps") { AppsScreen(onOutcome) }
                    composable("categories") { CategoriesScreen(onOutcome) }
                    composable("settings") { SettingsScreen(onOutcome) }
                    composable("quiz") { ChangeQuizScreen(onDone = { nav.popBackStack() }) }
                }
            }
        }
    }
}
