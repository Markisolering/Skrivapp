package se.skrivapp.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import se.skrivapp.R

/** Färger som karaktärer kan få (namn och avatar). */
val CharacterColors = listOf(
    Color(0xFF7C6CFF), Color(0xFF30D158), Color(0xFFFF7A59), Color(0xFF0A84FF),
    Color(0xFFFF375F), Color(0xFFFFB340), Color(0xFF40C8E0), Color(0xFFAC8E68),
)

fun characterColor(index: Int): Color = CharacterColors[Math.floorMod(index, CharacterColors.size)]

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

/** Färger för glas-designen. */
@Immutable
data class GlassColors(
    val dark: Boolean,
    val accent: Color,
    val text: Color,
    val secondaryText: Color,
    /** Fyllnad för glasytor. */
    val glassFill: Color,
    /** Starkare fyllnad (t.ex. dialoger) där bakgrunden inte kan suddas. */
    val glassFillStrong: Color,
    /** Ljus kant överst på glaset. */
    val rimTop: Color,
    val rimBottom: Color,
    val hairline: Color,
    val backgroundTop: Color,
    val backgroundBottom: Color,
    val blobs: List<Color>,
    val myBubble: Color,
    val danger: Color,
    val success: Color,
)

private val LightGlass = GlassColors(
    dark = false,
    accent = Color(0xFF0A7AFF),
    text = Color(0xFF111118),
    secondaryText = Color(0xFF6B6B78),
    glassFill = Color.White.copy(alpha = 0.55f),
    glassFillStrong = Color(0xFFF6F6FA).copy(alpha = 0.94f),
    rimTop = Color.White.copy(alpha = 0.95f),
    rimBottom = Color.White.copy(alpha = 0.25f),
    hairline = Color.Black.copy(alpha = 0.08f),
    backgroundTop = Color(0xFFEDEBFF),
    backgroundBottom = Color(0xFFFFF1EA),
    blobs = listOf(Color(0xFFB9C6FF), Color(0xFFFFC7D9), Color(0xFFBDF2E4), Color(0xFFFFE1B0)),
    myBubble = Color(0xFF0A7AFF),
    danger = Color(0xFFFF3B30),
    success = Color(0xFF34C759),
)

private val DarkGlass = GlassColors(
    dark = true,
    accent = Color(0xFF4DA3FF),
    text = Color(0xFFF5F5FA),
    secondaryText = Color(0xFFA1A1B0),
    glassFill = Color.White.copy(alpha = 0.10f),
    glassFillStrong = Color(0xFF1E1E28).copy(alpha = 0.94f),
    rimTop = Color.White.copy(alpha = 0.35f),
    rimBottom = Color.White.copy(alpha = 0.06f),
    hairline = Color.White.copy(alpha = 0.10f),
    backgroundTop = Color(0xFF0E0D1C),
    backgroundBottom = Color(0xFF16101C),
    blobs = listOf(Color(0xFF3B2F8F), Color(0xFF8A2D5C), Color(0xFF125E63), Color(0xFF6B4A12)),
    myBubble = Color(0xFF0A6CFF),
    danger = Color(0xFFFF453A),
    success = Color(0xFF30D158),
)

val LocalGlass = staticCompositionLocalOf { LightGlass }

object Glass {
    val colors: GlassColors @Composable get() = LocalGlass.current
}

private fun typography(): Typography {
    val base = Typography()
    fun TextStyle.inter(size: Int, weight: FontWeight, tracking: Double = -0.01) =
        copy(fontFamily = Inter, fontSize = size.sp, fontWeight = weight, letterSpacing = tracking.em)
    return base.copy(
        displaySmall = base.displaySmall.inter(34, FontWeight.Bold, -0.025),
        headlineLarge = base.headlineLarge.inter(32, FontWeight.Bold, -0.025),
        headlineMedium = base.headlineMedium.inter(28, FontWeight.Bold, -0.02),
        headlineSmall = base.headlineSmall.inter(22, FontWeight.Bold, -0.02),
        titleLarge = base.titleLarge.inter(20, FontWeight.SemiBold, -0.015),
        titleMedium = base.titleMedium.inter(17, FontWeight.SemiBold),
        titleSmall = base.titleSmall.inter(15, FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.inter(16, FontWeight.Normal),
        bodyMedium = base.bodyMedium.inter(15, FontWeight.Normal),
        bodySmall = base.bodySmall.inter(13, FontWeight.Normal, 0.0),
        labelLarge = base.labelLarge.inter(15, FontWeight.Medium),
        labelMedium = base.labelMedium.inter(13, FontWeight.Medium, 0.0),
        labelSmall = base.labelSmall.inter(11, FontWeight.Medium, 0.02),
    )
}

@Composable
fun SkrivTheme(content: @Composable () -> Unit) {
    val glass = if (isSystemInDarkTheme()) DarkGlass else LightGlass
    // Material används bara under huven (textfält, menyer); färgerna följer glas-temat.
    val scheme = if (glass.dark) {
        darkColorScheme(
            primary = glass.accent, onPrimary = Color.White,
            background = glass.backgroundTop, surface = glass.glassFillStrong,
            onSurface = glass.text, onSurfaceVariant = glass.secondaryText,
            surfaceContainer = Color(0xFF23232E), error = glass.danger,
        )
    } else {
        lightColorScheme(
            primary = glass.accent, onPrimary = Color.White,
            background = glass.backgroundTop, surface = glass.glassFillStrong,
            onSurface = glass.text, onSurfaceVariant = glass.secondaryText,
            surfaceContainer = Color(0xFFF7F7FB), error = glass.danger,
        )
    }
    CompositionLocalProvider(LocalGlass provides glass) {
        MaterialTheme(colorScheme = scheme, typography = typography(), content = content)
    }
}
