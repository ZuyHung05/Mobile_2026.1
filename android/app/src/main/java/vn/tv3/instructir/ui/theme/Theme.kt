package vn.tv3.instructir.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

private val LocalAppColors = staticCompositionLocalOf { DarkAppColors }
private val LocalIsDarkTheme = staticCompositionLocalOf { true }

/** Callback to toggle Light / Dark mode directly from any screen header. */
val LocalThemeToggle = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Central accessor for InstructIR design tokens. */
object AppTheme {
    val colors: AppColorPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalAppColors.current

    val isDark: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalIsDarkTheme.current

    val spacing: AppSpacing = AppSpacing
    val shapes: AppShapes = AppShapes
}

@Composable
fun InstructIRTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    onToggleTheme: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkAppColors else LightAppColors
    val materialColors = palette.toMaterialColorScheme(isDark = darkTheme)

    CompositionLocalProvider(
        LocalAppColors provides palette,
        LocalIsDarkTheme provides darkTheme,
        LocalThemeToggle provides onToggleTheme,
    ) {
        MaterialTheme(
            colorScheme = materialColors,
            typography = AppTypography,
            shapes = AppShapes.materialShapes,
            content = content,
        )
    }
}
