package cafe.jiahui.terminallauncher.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowInsetsControllerCompat
import cafe.jiahui.terminallauncher.model.Settings

private val DarkColorScheme = darkColorScheme(
    primary = UbuntuOrangeLight,
    secondary = UbuntuGreenLight,
    tertiary = UbuntuAubergineLight,
)

private val LightColorScheme = lightColorScheme(
    primary = UbuntuOrange,
    secondary = UbuntuGreen,
    tertiary = UbuntuAubergine,
)

@Composable
fun TerminalLauncherTheme(
    themeMode: String = Settings.THEME_SYSTEM,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        Settings.THEME_LIGHT -> false
        Settings.THEME_DARK -> true
        else -> isSystemInDarkTheme()
    }
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    // The platform theme cannot track an in-app light/dark override (ComponentActivity,
    // no AppCompatDelegate), so drive the system bar icon appearance directly here.
    // Bars are transparent (edge-to-edge + wallpaper), so what matters is icon lightness.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowInsetsControllerCompat(window, window.decorView).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
