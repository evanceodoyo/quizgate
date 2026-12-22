package dev.lockfeed.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

@Immutable
data class Feedback(val right: Color, val onRight: Color, val wrong: Color, val onWrong: Color)

private val LightFeedback = Feedback(Color(0xFFC8E6C9), Color(0xFF0B3D12), Color(0xFFFFCDD2), Color(0xFF5F0B0B))
private val DarkFeedback = Feedback(Color(0xFF1E4D24), Color(0xFFD3F5D6), Color(0xFF5C1F1F), Color(0xFFFFDAD6))

val LocalFeedback = staticCompositionLocalOf { LightFeedback }

private val Light = lightColorScheme(primary = Color(0xFF1F3A5F), secondary = Color(0xFF4A6572))
private val Dark = darkColorScheme(primary = Color(0xFFA9C7FF), secondary = Color(0xFFB0C9D6))

/** Material 3, following the system's light or dark theme, with system fonts only. */
@Composable
fun LockFeedTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalFeedback provides if (dark) DarkFeedback else LightFeedback) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
