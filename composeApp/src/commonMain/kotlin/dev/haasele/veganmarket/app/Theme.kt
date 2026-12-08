@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.haasele.veganmarket.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Warm/grünes "Cozy"-Farbschema: cremige Oberflächen (Brot, Pergament), frisches Blattgrün als Primärfarbe,
 * Ton/Terrakotta als Sekundär-, Honig als Tertiärfarbe. Alle Rollen nach Material 3 (Tonal-Palette, Container-Hierarchie).
 */
private val LightScheme = lightColorScheme(
    primary = Color(0xFF3B6A2B), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFBDF0A5), onPrimaryContainer = Color(0xFF062100),
    secondary = Color(0xFF8A5136), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDBCB), onSecondaryContainer = Color(0xFF331200),
    tertiary = Color(0xFF7B5B00), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDF98), onTertiaryContainer = Color(0xFF261A00),
    error = Color(0xFFB3382A), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD3), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFFF8EF), onBackground = Color(0xFF1F1B13),
    surface = Color(0xFFFFF8EF), onSurface = Color(0xFF1F1B13),
    surfaceVariant = Color(0xFFEBE2CF), onSurfaceVariant = Color(0xFF4C4639),
    surfaceDim = Color(0xFFE2D9CA), surfaceBright = Color(0xFFFFF8EF),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFBF2E4),
    surfaceContainer = Color(0xFFF6ECDD), surfaceContainerHigh = Color(0xFFF0E6D7),
    surfaceContainerHighest = Color(0xFFEAE0D1),
    outline = Color(0xFF7E7667), outlineVariant = Color(0xFFD0C6B3),
    inverseSurface = Color(0xFF353027), inverseOnSurface = Color(0xFFF9F0E1), inversePrimary = Color(0xFFA2D58B),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFA2D58B), onPrimary = Color(0xFF0F3800),
    primaryContainer = Color(0xFF235117), onPrimaryContainer = Color(0xFFBDF0A5),
    secondary = Color(0xFFFFB693), onSecondary = Color(0xFF532108),
    secondaryContainer = Color(0xFF6E391F), onSecondaryContainer = Color(0xFFFFDBCB),
    tertiary = Color(0xFFEFC045), onTertiary = Color(0xFF402D00),
    tertiaryContainer = Color(0xFF5C4300), onTertiaryContainer = Color(0xFFFFDF98),
    error = Color(0xFFFFB4A8), onError = Color(0xFF690003),
    errorContainer = Color(0xFF8F1D14), onErrorContainer = Color(0xFFFFDAD3),
    background = Color(0xFF17130C), onBackground = Color(0xFFEBE1D2),
    surface = Color(0xFF17130C), onSurface = Color(0xFFEBE1D2),
    surfaceVariant = Color(0xFF4C4639), onSurfaceVariant = Color(0xFFD0C6B3),
    surfaceDim = Color(0xFF17130C), surfaceBright = Color(0xFF3E382F),
    surfaceContainerLowest = Color(0xFF110E08), surfaceContainerLow = Color(0xFF1F1B13),
    surfaceContainer = Color(0xFF241F17), surfaceContainerHigh = Color(0xFF2F2A21),
    surfaceContainerHighest = Color(0xFF3A352B),
    outline = Color(0xFF999080), outlineVariant = Color(0xFF4C4639),
    inverseSurface = Color(0xFFEBE1D2), inverseOnSurface = Color(0xFF353027), inversePrimary = Color(0xFF3B6A2B),
)

/** Großzügige, weiche Ecken im Expressive-Stil. */
private val CozyShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun CozyTheme(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkScheme else LightScheme,
        // Federnde, "springy" Bewegung für alle Komponenten (Expressive Motion Scheme)
        motionScheme = MotionScheme.expressive(),
        shapes = CozyShapes,
        content = content,
    )
}
