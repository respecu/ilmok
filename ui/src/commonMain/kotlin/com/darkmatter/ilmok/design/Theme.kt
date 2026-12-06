package com.darkmatter.ilmok.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object Space {
    val line = 1.dp
    val tiny = 4.dp
    val small = 8.dp
    val medium = 12.dp
    val regular = 16.dp
    val large = 24.dp
}

internal object Layout {
    val sidebar = 192.dp
    val sidebarBreakpoint = 740.dp
    val splitBreakpoint = 1024.dp
    val detail = 312.dp
    val fullTable = 630.dp
    val inlineSearch = 500.dp
    const val projectColumnWeight = .55f
    val search = 220.dp
    val dateColumn = 106.dp
    val headerArt = 176.dp
    val headerHeight = 108.dp
    val rowHeight = 56.dp
    val control = 40.dp
    val icon = 18.dp
    val smallIcon = 14.dp
    val mark = 34.dp
    val settingsMax = 820.dp
}

internal data class Accents(
    val heroStart: Color, val heroEnd: Color,
    val artBack: Color, val artMiddle: Color, val artFace: Color, val artInk: Color,
)

private val day = lightColorScheme(
    primary = Color(0xFF6045BB), onPrimary = Color.White,
    primaryContainer = Color(0xFFECE7FB), onPrimaryContainer = Color(0xFF4F369E),
    secondary = Color(0xFF465680), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE9EDF7), onSecondaryContainer = Color(0xFF435071),
    tertiaryContainer = Color(0xFFE1F3EC), onTertiaryContainer = Color(0xFF26614B),
    background = Color(0xFFF6F7FA), onBackground = Color(0xFF202331),
    surface = Color.White, onSurface = Color(0xFF202331),
    surfaceVariant = Color(0xFFF3F4F8), onSurfaceVariant = Color(0xFF5C6171),
    outline = Color(0xFF787B89), outlineVariant = Color(0xFFE0E2EA),
    surfaceContainer = Color(0xFFF3F4F8), surfaceContainerHigh = Color(0xFFF5F4FA),
    errorContainer = Color(0xFFFFE8E3), onErrorContainer = Color(0xFF873C32),
)
private val night = darkColorScheme(
    primary = Color(0xFFC5B4FF), onPrimary = Color(0xFF2B195C),
    primaryContainer = Color(0xFF38304F), onPrimaryContainer = Color(0xFFDFD3FF),
    secondary = Color(0xFFBCC8EE), onSecondary = Color(0xFF202D4B),
    secondaryContainer = Color(0xFF2C3446), onSecondaryContainer = Color(0xFFC4CDE4),
    tertiaryContainer = Color(0xFF233E37), onTertiaryContainer = Color(0xFFA8DFC9),
    background = Color(0xFF14151D), onBackground = Color(0xFFF1EFF7),
    surface = Color(0xFF1D1F2A), onSurface = Color(0xFFF1EFF7),
    surfaceVariant = Color(0xFF292C39), onSurfaceVariant = Color(0xFFB1B3C5),
    outline = Color(0xFF9294A5), outlineVariant = Color(0xFF383B49),
    surfaceContainer = Color(0xFF292B38), surfaceContainerHigh = Color(0xFF303241),
    errorContainer = Color(0xFF4E302F), onErrorContainer = Color(0xFFFFBDB3),
)
private val lightAccents = Accents(Color(0xFFF0ECFC), Color(0xFFE1DBF5),
    Color(0xFFB3A1DF), Color(0xFFCCBDEB), Color(0xFFF7F4FF), Color(0xFF8068BC))
private val darkAccents = Accents(Color(0xFF2A263A), Color(0xFF39314E),
    Color(0xFF564674), Color(0xFF75618F), Color(0xFFB9A9D6), Color(0xFF544174))
internal val LocalAccents = staticCompositionLocalOf { lightAccents }

private fun type(size: Int, height: Int, weight: FontWeight) =
    TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = weight, fontSize = size.sp, lineHeight = height.sp)

private val deskType = Typography(
    headlineMedium = type(27, 35, FontWeight.Bold), headlineSmall = type(22, 30, FontWeight.Bold),
    titleLarge = type(19, 27, FontWeight.SemiBold), titleMedium = type(16, 23, FontWeight.SemiBold),
    titleSmall = type(14, 21, FontWeight.SemiBold), bodyLarge = type(15, 23, FontWeight.Normal),
    bodyMedium = type(14, 21, FontWeight.Normal), bodySmall = type(12, 18, FontWeight.Normal),
    labelLarge = type(13, 19, FontWeight.Medium), labelMedium = type(12, 17, FontWeight.Medium),
    labelSmall = type(11, 16, FontWeight.Medium),
)
private val deskShapes = Shapes(extraSmall = RoundedCornerShape(5.dp), small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp), extraLarge = RoundedCornerShape(20.dp))

@Composable
internal fun IlmokTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAccents provides if (dark) darkAccents else lightAccents) {
        MaterialTheme(colorScheme = if (dark) night else day, typography = deskType, shapes = deskShapes) {
            Surface(color = MaterialTheme.colorScheme.background, content = content)
        }
    }
}
