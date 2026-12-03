package cu.inre.chat.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Red = Color(0xFFE32636)

private val Dark = darkColorScheme(
    primary = Red,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF571820),
    onPrimaryContainer = Color(0xFFFFDADB),
    secondary = Color(0xFFBFC1CC),
    onSecondary = Color(0xFF292A32),
    secondaryContainer = Color(0xFF41424B),
    onSecondaryContainer = Color(0xFFE1E1EA),
    tertiary = Color(0xFFD5BFE8),
    onTertiary = Color(0xFF392A49),
    background = Color(0xFF101114),
    onBackground = Color(0xFFF4F4F5),
    surface = Color(0xFF191A1F),
    onSurface = Color(0xFFF4F4F5),
    surfaceVariant = Color(0xFF292A31),
    onSurfaceVariant = Color(0xFFC5C5CE),
    outline = Color(0xFF777780),
    outlineVariant = Color(0xFF44454D),
    inverseSurface = Color(0xFFE5E5EA),
    inverseOnSurface = Color(0xFF292A30),
    inversePrimary = Color(0xFFB32635),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val Light = lightColorScheme(
    primary = Red,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDADB),
    onPrimaryContainer = Color(0xFF410009),
    secondary = Color(0xFF555660),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE4E3ED),
    onSecondaryContainer = Color(0xFF191A22),
    tertiary = Color(0xFF665078),
    onTertiary = Color.White,
    background = Color(0xFFF6F6F8),
    onBackground = Color(0xFF19191D),
    surface = Color.White,
    onSurface = Color(0xFF19191D),
    surfaceVariant = Color(0xFFEAEAF0),
    onSurfaceVariant = Color(0xFF484850),
    outline = Color(0xFF777780),
    outlineVariant = Color(0xFFD0D0D8),
    inverseSurface = Color(0xFF2E2E34),
    inverseOnSurface = Color(0xFFF4F4F7),
    inversePrimary = Color(0xFFFFB3B8),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

@Composable
fun InreTheme(themeMode: String, content: @Composable () -> Unit) {
    val dark = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }

    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        content = content
    )
}
