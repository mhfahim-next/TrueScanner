package com.truescanner.app.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat

// Paper and ink. The red of a rubber stamp is kept for one thing only: taking a scan.
private val Light = lightColorScheme(
    primary = Color(0xFF1D3A8F), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE3FA), onPrimaryContainer = Color(0xFF10245F),
    secondary = Color(0xFF515B73), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2E7F5), onSecondaryContainer = Color(0xFF1B2745),
    tertiary = Color(0xFFBF3B27), onTertiary = Color.White,
    background = Color(0xFFF8F9FC), onBackground = Color(0xFF171A22),
    surface = Color(0xFFF8F9FC), onSurface = Color(0xFF171A22),
    surfaceVariant = Color(0xFFE4E7EF), onSurfaceVariant = Color(0xFF4C5364),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF2F4F9),
    surfaceContainer = Color(0xFFECEFF6), surfaceContainerHigh = Color(0xFFE6E9F2),
    surfaceContainerHighest = Color(0xFFDFE3ED),
    outline = Color(0xFF767D8F), outlineVariant = Color(0xFFCBD0DD),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFB1C1FF), onPrimary = Color(0xFF12286B),
    primaryContainer = Color(0xFF2B4597), onPrimaryContainer = Color(0xFFDFE5FF),
    secondary = Color(0xFFBCC5DC), onSecondary = Color(0xFF263047),
    secondaryContainer = Color(0xFF303B57), onSecondaryContainer = Color(0xFFDCE3F7),
    tertiary = Color(0xFFD9523C), onTertiary = Color.White,
    background = Color(0xFF10131A), onBackground = Color(0xFFE3E6EE),
    surface = Color(0xFF10131A), onSurface = Color(0xFFE3E6EE),
    surfaceVariant = Color(0xFF3B4150), onSurfaceVariant = Color(0xFFB9BFCE),
    surfaceContainerLowest = Color(0xFF0A0C11), surfaceContainerLow = Color(0xFF161A23),
    surfaceContainer = Color(0xFF1B202A), surfaceContainerHigh = Color(0xFF252B37),
    surfaceContainerHighest = Color(0xFF303745),
    outline = Color(0xFF8A91A3), outlineVariant = Color(0xFF3B4150),
)

@Composable
fun ScannerTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)

private var darkRooms = 0

/** Camera, crop and filter are dark whatever the phone's setting, so the page is judged against black. */
@Composable
fun DarkRoom(content: @Composable () -> Unit) {
    val window = LocalActivity.current?.window
    val systemDark = isSystemInDarkTheme()
    DisposableEffect(window) {
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        fun light(on: Boolean) { bars?.isAppearanceLightStatusBars = on; bars?.isAppearanceLightNavigationBars = on }
        darkRooms++; light(false)
        // During a transition the next dark screen arrives before this one leaves, so only the last one out restores the bars.
        onDispose { if (--darkRooms == 0) light(!systemDark) }
    }
    MaterialTheme(colorScheme = Dark) { Surface(color = Color.Black, contentColor = Color.White, content = content) }
}
