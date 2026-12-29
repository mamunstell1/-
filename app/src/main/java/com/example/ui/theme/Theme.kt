package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColors = lightColorScheme(
    primary = EmeraldDeep,
    onPrimary = Color.White,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = OnEmeraldContainer,
    secondary = JadeSecondary,
    onSecondary = Color.White,
    secondaryContainer = JadeContainer,
    onSecondaryContainer = OnJadeContainer,
    tertiary = TerracottaAccent,
    onTertiary = Color.White,
    tertiaryContainer = TerracottaContainer,
    onTertiaryContainer = OnTerracottaContainer,
    background = AlabasterBg,
    onBackground = InkPrimary,
    surface = SurfaceWhite,
    onSurface = InkPrimary,
    surfaceVariant = SurfaceMist,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = SurfaceWhite,
    surfaceContainerLow = AlabasterBg,
    surfaceContainer = SurfaceMist,
    surfaceContainerHigh = SurfaceMistHigh,
    surfaceContainerHighest = SurfaceMistHighest,
    outline = OutlineMist,
    outlineVariant = OutlineVariantMist,
    error = StatusErrorLight,
    onError = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = MintLuminous,
    onPrimary = OnMintDark,
    primaryContainer = DeepTealContainer,
    onPrimaryContainer = OnDeepTealContainer,
    secondary = SoftSage,
    onSecondary = OnSoftSage,
    secondaryContainer = SoftSageContainer,
    onSecondaryContainer = OnDeepTealContainer,
    tertiary = CoralWarm,
    onTertiary = OnCoralDark,
    tertiaryContainer = CoralDarkContainer,
    onTertiaryContainer = CoralWarm,
    background = NightBg,
    onBackground = MistTextDark,
    surface = NightSurface,
    onSurface = MistTextDark,
    surfaceVariant = NightSurfaceLow,
    onSurfaceVariant = MutedTextDark,
    surfaceContainerLowest = NightBg,
    surfaceContainerLow = NightSurface,
    surfaceContainer = NightSurfaceLow,
    surfaceContainerHigh = NightSurfaceHigh,
    surfaceContainerHighest = NightSurfaceHighest,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
    error = StatusErrorDark,
    onError = Color(0xFF690005),
)

val KothaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

@Composable
fun KothaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = KothaShapes,
        content = content,
    )
}
