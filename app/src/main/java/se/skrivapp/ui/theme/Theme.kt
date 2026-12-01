package se.skrivapp.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** Färger som karaktärer kan få (namn och avatar). */
val CharacterColors = listOf(
    Color(0xFF6C5CE7), Color(0xFF00A884), Color(0xFFE17055), Color(0xFF0984E3),
    Color(0xFFD63384), Color(0xFFFDA50F), Color(0xFF00B8D4), Color(0xFF8D6E63),
)

fun characterColor(index: Int): Color = CharacterColors[Math.floorMod(index, CharacterColors.size)]

@Composable
fun SkrivTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = Color(0xFFB4A9FF), secondary = Color(0xFF7FD8BE))
        else -> lightColorScheme(primary = Color(0xFF5B4BD6), secondary = Color(0xFF00876A))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
