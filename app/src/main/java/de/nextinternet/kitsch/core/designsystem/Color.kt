package de.nextinternet.kitsch.core.designsystem

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// High-contrast indie-gaming palette inspired by itch.io coral/crimson + vibrant teal/amber accents
private val CoralPrimaryLight = Color(0xFFC8283B)
private val OnCoralLight = Color(0xFFFFFFFF)
private val CoralContainerLight = Color(0xFFFFDAD9)
private val OnCoralContainerLight = Color(0xFF40000B)

private val TealSecondaryLight = Color(0xFF006874)
private val OnTealLight = Color(0xFFFFFFFF)
private val TealContainerLight = Color(0xFF9EEFFD)
private val OnTealContainerLight = Color(0xFF001F24)

private val AmberTertiaryLight = Color(0xFF8C5000)
private val OnAmberLight = Color(0xFFFFFFFF)
private val AmberContainerLight = Color(0xFFFFDCBE)
private val OnAmberContainerLight = Color(0xFF2D1600)

private val SurfaceLight = Color(0xFFFFF8F7)
private val OnSurfaceLight = Color(0xFF221919)
private val SurfaceVariantLight = Color(0xFFF4DDDC)
private val OnSurfaceVariantLight = Color(0xFF534343)

private val CoralPrimaryDark = Color(0xFFFFB3B4)
private val OnCoralDark = Color(0xFF680016)
private val CoralContainerDark = Color(0xFF920023)
private val OnCoralContainerDark = Color(0xFFFFDAD9)

private val TealSecondaryDark = Color(0xFF81D3E1)
private val OnTealDark = Color(0xFF00363D)
private val TealContainerDark = Color(0xFF004F58)
private val OnTealContainerDark = Color(0xFF9EEFFD)

private val AmberTertiaryDark = Color(0xFFFFB870)
private val OnAmberDark = Color(0xFF4A2800)
private val AmberContainerDark = Color(0xFF6A3B00)
private val OnAmberContainerDark = Color(0xFFFFDCBE)

private val SurfaceDark = Color(0xFF1A1111)
private val OnSurfaceDark = Color(0xFFF0DEDD)
private val SurfaceVariantDark = Color(0xFF534343)
private val OnSurfaceVariantDark = Color(0xFFD8C2C1)

val KitschLightColorScheme = lightColorScheme(
    primary = CoralPrimaryLight,
    onPrimary = OnCoralLight,
    primaryContainer = CoralContainerLight,
    onPrimaryContainer = OnCoralContainerLight,
    secondary = TealSecondaryLight,
    onSecondary = OnTealLight,
    secondaryContainer = TealContainerLight,
    onSecondaryContainer = OnTealContainerLight,
    tertiary = AmberTertiaryLight,
    onTertiary = OnAmberLight,
    tertiaryContainer = AmberContainerLight,
    onTertiaryContainer = OnAmberContainerLight,
    background = SurfaceLight,
    onBackground = OnSurfaceLight,
    surface = SurfaceLight,
    onSurface = OnSurfaceLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnSurfaceVariantLight,
)

val KitschDarkColorScheme = darkColorScheme(
    primary = CoralPrimaryDark,
    onPrimary = OnCoralDark,
    primaryContainer = CoralContainerDark,
    onPrimaryContainer = OnCoralContainerDark,
    secondary = TealSecondaryDark,
    onSecondary = OnTealDark,
    secondaryContainer = TealContainerDark,
    onSecondaryContainer = OnTealContainerDark,
    tertiary = AmberTertiaryDark,
    onTertiary = OnAmberDark,
    tertiaryContainer = AmberContainerDark,
    onTertiaryContainer = OnAmberContainerDark,
    background = SurfaceDark,
    onBackground = OnSurfaceDark,
    surface = SurfaceDark,
    onSurface = OnSurfaceDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceVariantDark,
)
