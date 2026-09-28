package de.ble1st.telefon.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// Grün als Grundton (Annehmen-Farbe), falls keine dynamischen Farben verfügbar sind.
private val LightColors = lightColorScheme(
    primary = Color(0xFF1F6B45),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFA7F3C3),
    onPrimaryContainer = Color(0xFF002111),
    secondary = Color(0xFF4F6354),
    secondaryContainer = Color(0xFFD1E8D5),
    tertiary = Color(0xFF3B6470),
    background = Color(0xFFF6F8F5),
    surface = Color(0xFFF6F8F5),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8CD7A8),
    onPrimary = Color(0xFF003920),
    primaryContainer = Color(0xFF005231),
    onPrimaryContainer = Color(0xFFA7F3C3),
    secondary = Color(0xFFB5CCBA),
    secondaryContainer = Color(0xFF374B3D),
    tertiary = Color(0xFFA3CDDA),
    background = Color(0xFF121512),
    surface = Color(0xFF121512),
)

/**
 * Material 3 Expressive: [MaterialExpressiveTheme] mit expressivem Motion-Scheme (federnde
 * Übergänge) und dynamischen Farben (Android 12+, bei minSdk 35 immer vorhanden). Braucht
 * material3 1.5.0-alpha, siehe libs.versions.toml.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TelefonTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor -> if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}
