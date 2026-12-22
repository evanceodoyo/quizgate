package dev.quizgate.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import dev.quizgate.app.data.ChangeOutcome
import dev.quizgate.app.ui.apps.AppsScreen
import dev.quizgate.app.quiz.QuizPurpose
import dev.quizgate.app.ui.learn.LearnScreen
import dev.quizgate.app.ui.home.HomeScreen
import dev.quizgate.app.ui.onboarding.OnboardingScreen
import dev.quizgate.app.ui.quiz.ChangeQuizScreen
import dev.quizgate.app.ui.settings.SettingsScreen
import dev.quizgate.app.ui.theme.QuizGateTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as QuizGateApp).container
        setContent {
            QuizGateTheme {
                val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)
                val s = settings ?: return@QuizGateTheme
                QuizGateRoot(container, onboardingDone = s.onboardingDone)
            }
        }
    }
}

private data class Tab(val route: String, val label: String, val title: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val TABS = listOf(
    Tab("home", "Home", "QuizGate", Icons.Outlined.Home, Icons.Filled.Home),
    Tab("learn", "Learn", "Learn", Icons.Outlined.School, Icons.Filled.School),
    Tab("settings", "Settings", "Settings", Icons.Outlined.Settings, Icons.Filled.Settings),
)

/** Screens opened from a tab: they get a back or close button and no bottom bar. */
private val SUB_TITLES = mapOf("apps" to "Locked apps", "quiz" to "Confirm change", "practice" to "Practice")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuizGateRoot(container: AppContainer, onboardingDone: Boolean) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val sub = route in SUB_TITLES

    val onOutcome: (ChangeOutcome) -> Unit = { outcome ->
        when (outcome) {
            ChangeOutcome.Applied -> Unit
            is ChangeOutcome.Refused -> scope.launch { snackbar.showSnackbar(outcome.message) }
            is ChangeOutcome.NeedsQuiz -> {
                container.quizRequest.value = QuizPurpose.Change(outcome.change)
                nav.navigate("quiz") { launchSingleTop = true }
            }
        }
    }
    val practise: (QuizPurpose.Practice) -> Unit = { p ->
        container.quizRequest.value = p
        nav.navigate("practice") { launchSingleTop = true }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (onboardingDone) {
                TopAppBar(
                    title = { Text(SUB_TITLES[route] ?: TABS.firstOrNull { it.route == route }?.title ?: "QuizGate") },
                    navigationIcon = {
                        if (sub) {
                            IconButton(onClick = { nav.popBackStack() }) {
                                if (route == "apps") Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                                else Icon(Icons.Filled.Close, contentDescription = "Close")
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (onboardingDone && !sub) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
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
                            icon = { Icon(if (route == tab.route) tab.selectedIcon else tab.icon, contentDescription = null) },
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
                            onManageApps = { nav.navigate("apps") },
                            onOpenSettings = { nav.navigate("settings") },
                            onTurnOn = { scope.launch { onOutcome(container.rules.setProtection(true)) } },
                            onPractice = practise,
                        )
                    }
                    composable("learn") { LearnScreen(onOutcome, onPractice = practise) }
                    composable("settings") { SettingsScreen(onOutcome) }
                    composable("apps") { AppsScreen(onOutcome) }
                    composable("quiz") { ChangeQuizScreen(onDone = { nav.popBackStack() }) }
                    composable("practice") { ChangeQuizScreen(onDone = { nav.popBackStack() }) }
                }
            }
        }
    }
}
