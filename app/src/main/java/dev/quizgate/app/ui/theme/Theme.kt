package dev.quizgate.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Right/wrong colours. Right and wrong are always shown with an icon and a word as well. */
@Immutable
data class Feedback(
    val right: Color,
    val onRight: Color,
    val rightStrong: Color,
    val wrong: Color,
    val onWrong: Color,
    val wrongStrong: Color,
)

private val LightFeedback = Feedback(
    right = Color(0xFFE3F1E7), onRight = Color(0xFF173A24), rightStrong = Color(0xFF2E7D4F),
    wrong = Color(0xFFF8E4E1), onWrong = Color(0xFF4A1A14), wrongStrong = Color(0xFFB3412F),
)
private val DarkFeedback = Feedback(
    right = Color(0xFF1C2E24), onRight = Color(0xFFCDE8D5), rightStrong = Color(0xFF7CC497),
    wrong = Color(0xFF35211F), onWrong = Color(0xFFF2D3CE), wrongStrong = Color(0xFFE38D7F),
)

val LocalFeedback = staticCompositionLocalOf { DarkFeedback }

// A calm blue-grey palette with a single muted blue accent.
private val Dark = darkColorScheme(
    primary = Color(0xFFA8C1EC),
    onPrimary = Color(0xFF13274A),
    primaryContainer = Color(0xFF2B3B57),
    onPrimaryContainer = Color(0xFFD8E3F8),
    secondary = Color(0xFFB6C2D4),
    onSecondary = Color(0xFF223042),
    secondaryContainer = Color(0xFF323C4A),
    onSecondaryContainer = Color(0xFFD6DEEA),
    tertiary = Color(0xFF7CC497),
    onTertiary = Color(0xFF0E2A19),
    error = Color(0xFFE38D7F),
    onError = Color(0xFF3B0D07),
    errorContainer = Color(0xFF4A2621),
    onErrorContainer = Color(0xFFF7D5CF),
    background = Color(0xFF15181D),
    onBackground = Color(0xFFE2E5EA),
    surface = Color(0xFF15181D),
    onSurface = Color(0xFFE2E5EA),
    surfaceVariant = Color(0xFF2A3038),
    onSurfaceVariant = Color(0xFF9EA6B1),
    surfaceContainerLowest = Color(0xFF101317),
    surfaceContainerLow = Color(0xFF191D23),
    surfaceContainer = Color(0xFF1D2128),
    surfaceContainerHigh = Color(0xFF242932),
    surfaceContainerHighest = Color(0xFF2C323C),
    outline = Color(0xFF4A525D),
    outlineVariant = Color(0xFF30363F),
    inverseSurface = Color(0xFFE2E5EA),
    inverseOnSurface = Color(0xFF1D2128),
    inversePrimary = Color(0xFF3B5A8F),
)

private val Light = lightColorScheme(
    primary = Color(0xFF3B5A8F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE5F6),
    onPrimaryContainer = Color(0xFF132A4F),
    secondary = Color(0xFF56627A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE1E6EF),
    onSecondaryContainer = Color(0xFF1C2535),
    tertiary = Color(0xFF2E7D4F),
    onTertiary = Color(0xFFFFFFFF),
    error = Color(0xFFB3412F),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF8E4E1),
    onErrorContainer = Color(0xFF4A1A14),
    background = Color(0xFFF5F6F8),
    onBackground = Color(0xFF1A1D22),
    surface = Color(0xFFF5F6F8),
    onSurface = Color(0xFF1A1D22),
    surfaceVariant = Color(0xFFE4E7EC),
    onSurfaceVariant = Color(0xFF59616C),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFBFBFC),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFEDEFF2),
    surfaceContainerHighest = Color(0xFFE6E9ED),
    outline = Color(0xFFBCC2CB),
    outlineVariant = Color(0xFFE1E4E9),
    inverseSurface = Color(0xFF2A2E35),
    inverseOnSurface = Color(0xFFF1F2F4),
    inversePrimary = Color(0xFFA8C1EC),
)

private val Type = Typography().let { t ->
    t.copy(
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Medium),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Medium),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.Medium),
    )
}

private val ShapeSet = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

/** QuizGate's theme, following the system's light or dark setting. */
@Composable
fun QuizGateTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    CompositionLocalProvider(LocalFeedback provides if (dark) DarkFeedback else LightFeedback) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, shapes = ShapeSet, content = content)
    }
}

private val CATEGORY_ICONS = mapOf(
    "geography" to Icons.Outlined.TravelExplore,
    "africa" to Icons.Outlined.Public,
    "history" to Icons.Outlined.AccountBalance,
    "science" to Icons.Outlined.Science,
    "space" to Icons.Outlined.RocketLaunch,
    "nature-and-human-body" to Icons.Outlined.Eco,
    "arts-and-literature" to Icons.Outlined.Palette,
    "sport" to Icons.Outlined.SportsSoccer,
    "c" to Icons.Outlined.Code,
    "dsa" to Icons.Outlined.AccountTree,
    "system-design" to Icons.Outlined.Dns,
)

/** A Material icon for each bundled category; imported decks share a generic one. */
fun categoryIcon(id: String): ImageVector = CATEGORY_ICONS[id] ?: Icons.Outlined.Style

/** The categories mostly for programmers, shown in their own section. */
val PROGRAMMING_CATEGORIES = setOf("c", "dsa", "system-design")

/** The general-knowledge categories that ship with the app. */
val GENERAL_CATEGORIES = setOf(
    "geography", "africa", "history", "science", "space", "nature-and-human-body", "arts-and-literature", "sport",
)
