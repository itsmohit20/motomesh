package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val MotoMeshDarkColorScheme = darkColorScheme(
    primary = SafetyLime,
    onPrimary = JetInk,
    primaryContainer = SafetyLimeDim,
    onPrimaryContainer = SafetyLime,
    secondary = SignalAmber,
    onSecondary = JetInk,
    secondaryContainer = SignalAmberDim,
    onSecondaryContainer = SignalAmber,
    tertiary = ElectricCyan,
    onTertiary = JetInk,
    tertiaryContainer = ElectricCyanDim,
    onTertiaryContainer = ElectricCyan,
    background = AsphaltObsidian,
    onBackground = CockpitWhite,
    surface = CarbonSlate,
    onSurface = CockpitWhite,
    surfaceVariant = GunmetalSurface,
    onSurfaceVariant = TelemetryGray,
    outline = RimBorder,
    outlineVariant = MutedSteel,
    error = BrakeCrimson,
    onError = CockpitWhite,
    errorContainer = BrakeCrimsonDim,
    onErrorContainer = BrakeCrimson
)

val MotoMeshShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MotoMeshTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = MotoMeshDarkColorScheme,
        typography = MotoMeshTypography,
        shapes = MotoMeshShapes,
        content = content
    )
}
