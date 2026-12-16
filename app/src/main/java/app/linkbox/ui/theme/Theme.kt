package app.linkbox.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.linkbox.R
import app.linkbox.repo

val Pretendard = FontFamily(
    Font(R.font.pretendard_regular, FontWeight.Normal),
    Font(R.font.pretendard_medium, FontWeight.Medium),
    Font(R.font.pretendard_semibold, FontWeight.SemiBold),
    Font(R.font.pretendard_bold, FontWeight.Bold),
    Font(R.font.pretendard_extrabold, FontWeight.ExtraBold),
    Font(R.font.pretendard_extrabold, FontWeight.Black),
)

/** Gallery concept: near-black canvas, raised dark cards, mint accent. */
private val DarkColors = darkColorScheme(
    primary = Color(0xFF7CF0C3),
    onPrimary = Color(0xFF0B1F18),
    primaryContainer = Color(0xFF1E3A31),
    onPrimaryContainer = Color(0xFFA8F7DA),
    secondary = Color(0xFFB8C4FF),
    onSecondary = Color(0xFF111114),
    secondaryContainer = Color(0xFF2A2A33),
    onSecondaryContainer = Color(0xFFE6E6EE),
    tertiary = Color(0xFFFFC857),
    onTertiary = Color(0xFF2A1E00),
    tertiaryContainer = Color(0xFF3A3220),
    onTertiaryContainer = Color(0xFFFFE3A3),
    background = Color(0xFF111114),
    onBackground = Color(0xFFF2F2F5),
    surface = Color(0xFF111114),
    onSurface = Color(0xFFF2F2F5),
    surfaceVariant = Color(0xFF26262C),
    onSurfaceVariant = Color(0xFF9A9AA6),
    surfaceContainerLowest = Color(0xFF0C0C0E),
    surfaceContainerLow = Color(0xFF1A1A1F),
    surfaceContainer = Color(0xFF1C1C21),
    surfaceContainerHigh = Color(0xFF24242A),
    surfaceContainerHighest = Color(0xFF2C2C33),
    outline = Color(0xFF4A4A55),
    outlineVariant = Color(0xFF2C2C33),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF2B0000),
    inverseSurface = Color(0xFFF2F2F5),
    inverseOnSurface = Color(0xFF111114),
    inversePrimary = Color(0xFF0E7A55),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B8A5F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC9F5E3),
    onPrimaryContainer = Color(0xFF00382A),
    secondary = Color(0xFF4A57A8),
    secondaryContainer = Color(0xFFE6E8F5),
    onSecondaryContainer = Color(0xFF1B1F3B),
    tertiary = Color(0xFF9A6A00),
    tertiaryContainer = Color(0xFFFFEFC7),
    onTertiaryContainer = Color(0xFF3A2800),
    background = Color(0xFFF4F4F7),
    onBackground = Color(0xFF111114),
    surface = Color(0xFFF4F4F7),
    onSurface = Color(0xFF111114),
    surfaceVariant = Color(0xFFE6E6EC),
    onSurfaceVariant = Color(0xFF5E5E6A),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFEDEDF2),
    surfaceContainerHighest = Color(0xFFE4E4EA),
    outline = Color(0xFFB4B4BF),
    outlineVariant = Color(0xFFE0E0E6),
    error = Color(0xFFC62828),
)

private fun pretendardTypography(): Typography {
    val base = Typography()
    fun TextStyle.p(weight: FontWeight? = null, size: Int? = null, ls: Float = -0.2f) = copy(
        fontFamily = Pretendard,
        fontWeight = weight ?: fontWeight,
        fontSize = size?.sp ?: fontSize,
        letterSpacing = ls.sp,
    )
    return Typography(
        displayLarge = base.displayLarge.p(FontWeight.ExtraBold, ls = -1f),
        displayMedium = base.displayMedium.p(FontWeight.ExtraBold, ls = -1f),
        displaySmall = base.displaySmall.p(FontWeight.ExtraBold, ls = -0.8f),
        headlineLarge = base.headlineLarge.p(FontWeight.ExtraBold, ls = -0.8f),
        headlineMedium = base.headlineMedium.p(FontWeight.ExtraBold, 28, ls = -0.8f),
        headlineSmall = base.headlineSmall.p(FontWeight.Bold, 22, ls = -0.5f),
        titleLarge = base.titleLarge.p(FontWeight.Bold, 21, ls = -0.4f),
        titleMedium = base.titleMedium.p(FontWeight.Bold, 16),
        titleSmall = base.titleSmall.p(FontWeight.SemiBold, 14),
        bodyLarge = base.bodyLarge.p(FontWeight.Normal, 16, ls = -0.1f),
        bodyMedium = base.bodyMedium.p(FontWeight.Normal, 14, ls = -0.1f),
        bodySmall = base.bodySmall.p(FontWeight.Normal, 12, ls = 0f),
        labelLarge = base.labelLarge.p(FontWeight.SemiBold, 14, ls = 0f),
        labelMedium = base.labelMedium.p(FontWeight.Medium, 12, ls = 0f),
        labelSmall = base.labelSmall.p(FontWeight.Medium, 11, ls = 0f),
    )
}

private val AppTypography = pretendardTypography()

/** True when the app is drawing its dark (gallery) scheme. */
val LocalIsDark = staticCompositionLocalOf { true }

@Composable
fun LinkBoxTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val settings by context.repo.uiSettings.collectAsStateWithLifecycle()
    val dark = when (settings.themeMode) {
        1 -> false
        2 -> isSystemInDarkTheme()
        else -> true
    }
    val a = settings.accent
    val scheme = if (dark) DarkColors.copy(
        primary = Color(a.dark), onPrimary = Color(a.onDark),
        primaryContainer = Color(a.darkContainer), onPrimaryContainer = Color(a.onDarkContainer),
        inversePrimary = Color(a.light),
    ) else LightColors.copy(
        primary = Color(a.light), primaryContainer = Color(a.lightContainer),
        onPrimaryContainer = Color(a.onLightContainer), inversePrimary = Color(a.dark),
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val ctrl = WindowCompat.getInsetsController(window, view)
            ctrl.isAppearanceLightStatusBars = !dark
            ctrl.isAppearanceLightNavigationBars = !dark
        }
    }

    val density = LocalDensity.current
    val scaled = Density(density.density, density.fontScale * settings.fontScale)
    CompositionLocalProvider(LocalDensity provides scaled, LocalIsDark provides dark) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
    }
}
