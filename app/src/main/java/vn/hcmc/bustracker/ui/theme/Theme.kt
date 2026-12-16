package vn.hcmc.bustracker.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color

private val FallbackLight = lightColorScheme(
    primary = Color(0xFF00696E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF6FF6FF),
    onPrimaryContainer = Color(0xFF002022),
    secondary = Color(0xFF4CA6AE),
    onSecondary = Color(0xFFFFFFFF),
    tertiary = Color(0xFFE0A800),
    onTertiary = Color(0xFF402D00),
)

private val FallbackDark = darkColorScheme(
    primary = Color(0xFF47D9E4),
    onPrimary = Color(0xFF003639),
    primaryContainer = Color(0xFF004F54),
    onPrimaryContainer = Color(0xFF6FF6FF),
    secondary = Color(0xFF74CDD6),
    onSecondary = Color(0xFF003639),
    tertiary = Color(0xFFFDBF2F),
    onTertiary = Color(0xFF402D00),
)

@Composable
fun HcmcBusTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(LocalContext.current)
            else dynamicLightColorScheme(LocalContext.current)
        darkTheme -> FallbackDark
        else -> FallbackLight
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}